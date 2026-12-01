package com.manypost.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import com.manypost.common.exception.ValidationException;
import com.manypost.storage.StorageLimits;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class FfmpegService {

    private static final BigDecimal MAX_DURATION_SEC = BigDecimal.valueOf(90.0);
    private static final List<Double> CANDIDATE_SECONDS = List.of(1.0, 2.0, 3.0);

    private final MediaCommandRunner commandRunner;
    private final ObjectMapper objectMapper;
    private final String ffmpegPath;
    private final String ffprobePath;
    private final Duration timeout;

    public FfmpegService(
            MediaCommandRunner commandRunner,
            ObjectMapper objectMapper,
            AppProperties props
    ) {
        this.commandRunner = commandRunner;
        this.objectMapper = objectMapper;
        AppProperties.Media media = props.media();
        this.ffmpegPath = media != null && StringUtils.hasText(media.ffmpegPath()) ? media.ffmpegPath().trim() : "ffmpeg";
        this.ffprobePath = media != null && StringUtils.hasText(media.ffprobePath()) ? media.ffprobePath().trim() : "ffprobe";
        int timeoutSec = media != null && media.timeoutSeconds() > 0 ? media.timeoutSeconds() : 60;
        this.timeout = Duration.ofSeconds(timeoutSec);
    }

    public VideoProbeResult probe(Path videoPath) {
        long fileSizeBytes;
        try {
            fileSizeBytes = Files.size(videoPath);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read video file size: " + videoPath, ex);
        }
        StorageLimits.validateFileSize(fileSizeBytes, com.manypost.storage.StorageResourceType.VIDEO);

        List<String> cmd = List.of(
                ffprobePath,
                "-v", "quiet",
                "-print_format", "json",
                "-show_format",
                "-show_streams",
                videoPath.toAbsolutePath().toString()
        );

        MediaCommandRunner.CommandResult result = commandRunner.run(cmd, timeout);
        if (result.exitCode() != 0) {
            throw new ValidationException("Failed to inspect video with ffprobe: " + summarizeError(result.stderr()));
        }

        VideoProbeResult probe = parseProbeJson(result.stdout(), fileSizeBytes);
        validateProbe(probe);
        return probe;
    }

    public Path extractFrame(Path videoPath, double second, Path outPath) {
        try {
            if (outPath.getParent() != null) {
                Files.createDirectories(outPath.getParent());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to create output directory for frame", ex);
        }

        String formattedSec = String.format(Locale.US, "%.1f", Math.max(0.0, second));
        List<String> cmd = List.of(
                ffmpegPath,
                "-y",
                "-ss", formattedSec,
                "-i", videoPath.toAbsolutePath().toString(),
                "-frames:v", "1",
                "-q:v", "2",
                outPath.toAbsolutePath().toString()
        );

        MediaCommandRunner.CommandResult result = commandRunner.run(cmd, timeout);
        if (result.exitCode() != 0) {
            throw new IllegalStateException("ffmpeg frame extraction failed: " + summarizeError(result.stderr()));
        }
        return outPath;
    }

    public List<CandidateFrame> extractCandidateFrames(Path videoPath, double durationSec, Path outDir) {
        List<CandidateFrame> frames = new ArrayList<>();
        double safeMax = Math.max(0.1, durationSec - 0.1);
        for (int i = 0; i < CANDIDATE_SECONDS.size(); i++) {
            double target = CANDIDATE_SECONDS.get(i);
            double actualSecond = Math.min(target, safeMax);
            Path outPath = outDir.resolve("candidate_" + (i + 1) + ".jpg");
            extractFrame(videoPath, actualSecond, outPath);
            frames.add(new CandidateFrame(target, outPath));
        }
        return frames;
    }

    public List<Path> extractContextFrames(Path videoPath, double durationSec, int count, Path outDir) {
        int safeCount = Math.max(1, count);
        List<Path> frames = new ArrayList<>();
        for (int i = 0; i < safeCount; i++) {
            double second = Math.max(0.1, durationSec * (i + 1.0) / (safeCount + 1.0));
            Path outPath = outDir.resolve("context_" + (i + 1) + ".jpg");
            extractFrame(videoPath, second, outPath);
            frames.add(outPath);
        }
        return frames;
    }

    private VideoProbeResult parseProbeJson(String json, long fileSizeBytes) {
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode streams = root.path("streams");
            JsonNode videoStream = null;
            if (streams.isArray()) {
                for (JsonNode stream : streams) {
                    if ("video".equalsIgnoreCase(stream.path("codec_type").asText())) {
                        videoStream = stream;
                        break;
                    }
                }
            }
            if (videoStream == null) {
                throw new ValidationException("No video stream found in uploaded file");
            }

            int width = videoStream.path("width").asInt(0);
            int height = videoStream.path("height").asInt(0);

            String durationText = root.path("format").path("duration").asText("");
            if (!StringUtils.hasText(durationText)) {
                durationText = videoStream.path("duration").asText("");
            }
            if (!StringUtils.hasText(durationText)) {
                throw new ValidationException("Could not determine video duration");
            }

            BigDecimal durationSec = new BigDecimal(durationText.trim()).setScale(1, RoundingMode.HALF_UP);
            return new VideoProbeResult(durationSec, width, height, fileSizeBytes);
        } catch (ValidationException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ValidationException("Invalid ffprobe metadata output");
        }
    }

    private void validateProbe(VideoProbeResult probe) {
        if (probe.width() <= 0 || probe.height() <= 0) {
            throw new ValidationException("Invalid video dimensions");
        }
        if (probe.height() <= probe.width()) {
            throw new ValidationException("Video must be vertical (height > width), got "
                    + probe.width() + "x" + probe.height());
        }
        if (probe.durationSec().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("Video duration must be greater than 0 seconds");
        }
        if (probe.durationSec().compareTo(MAX_DURATION_SEC) > 0) {
            throw new ValidationException("Video duration (" + probe.durationSec() + "s) exceeds 90s limit");
        }
    }

    private String summarizeError(String stderr) {
        if (!StringUtils.hasText(stderr)) {
            return "unknown error";
        }
        String trimmed = stderr.trim();
        return trimmed.length() > 300 ? trimmed.substring(trimmed.length() - 300) : trimmed;
    }

    public record CandidateFrame(double second, Path filePath) {}
}
