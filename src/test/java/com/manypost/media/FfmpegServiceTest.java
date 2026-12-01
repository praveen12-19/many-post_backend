package com.manypost.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manypost.common.config.AppProperties;
import com.manypost.common.exception.ValidationException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FfmpegServiceTest {

    @TempDir
    Path tempDir;

    private AppProperties props() {
        return new AppProperties(
                "Asia/Kolkata", null, null, null, null,
                new AppProperties.Media("ffmpeg", "ffprobe", 60, true),
                null,
                null
        );
    }

    @Test
    void probe_validVerticalVideo_returnsParsedMetadata() throws Exception {
        Path videoFile = tempDir.resolve("reel.mp4");
        Files.writeString(videoFile, "fake-video-bytes");

        String ffprobeJson = """
                {
                  "streams": [
                    { "codec_type": "video", "width": 1080, "height": 1920 }
                  ],
                  "format": { "duration": "24.56" }
                }
                """;

        FfmpegService service = new FfmpegService(
                (cmd, timeout) -> new MediaCommandRunner.CommandResult(0, ffprobeJson, ""),
                new ObjectMapper(),
                props()
        );

        VideoProbeResult result = service.probe(videoFile);
        assertEquals(1080, result.width());
        assertEquals(1920, result.height());
        assertEquals(new BigDecimal("24.6"), result.durationSec());
    }

    @Test
    void probe_rejectsHorizontalOrOver90sVideo() throws Exception {
        Path videoFile = tempDir.resolve("wide.mp4");
        Files.writeString(videoFile, "fake-video-bytes");

        String horizontalJson = """
                {
                  "streams": [
                    { "codec_type": "video", "width": 1920, "height": 1080 }
                  ],
                  "format": { "duration": "15.0" }
                }
                """;

        FfmpegService horizontalService = new FfmpegService(
                (cmd, timeout) -> new MediaCommandRunner.CommandResult(0, horizontalJson, ""),
                new ObjectMapper(),
                props()
        );
        ValidationException horizEx = assertThrows(ValidationException.class, () -> horizontalService.probe(videoFile));
        assertTrue(horizEx.getMessage().contains("vertical"));

        String tooLongJson = """
                {
                  "streams": [
                    { "codec_type": "video", "width": 1080, "height": 1920 }
                  ],
                  "format": { "duration": "95.0" }
                }
                """;

        FfmpegService longService = new FfmpegService(
                (cmd, timeout) -> new MediaCommandRunner.CommandResult(0, tooLongJson, ""),
                new ObjectMapper(),
                props()
        );
        ValidationException longEx = assertThrows(ValidationException.class, () -> longService.probe(videoFile));
        assertTrue(longEx.getMessage().contains("90s"));
    }

    @Test
    void extractCandidateAndContextFrames_invokesFfmpegWithExpectedArgs() throws Exception {
        Path videoFile = tempDir.resolve("reel.mp4");
        Files.writeString(videoFile, "fake");
        List<List<String>> recordedCommands = new ArrayList<>();

        FfmpegService service = new FfmpegService(
                (cmd, timeout) -> {
                    recordedCommands.add(cmd);
                    return new MediaCommandRunner.CommandResult(0, "", "");
                },
                new ObjectMapper(),
                props()
        );

        List<FfmpegService.CandidateFrame> candidates = service.extractCandidateFrames(videoFile, 12.0, tempDir);
        assertEquals(3, candidates.size());
        assertEquals(1.0, candidates.get(0).second());
        assertEquals(2.0, candidates.get(1).second());
        assertEquals(3.0, candidates.get(2).second());
        assertTrue(recordedCommands.get(0).contains("-frames:v"));
        assertTrue(recordedCommands.get(0).contains("-q:v"));

        recordedCommands.clear();
        List<Path> context = service.extractContextFrames(videoFile, 12.0, 5, tempDir);
        assertEquals(5, context.size());
        assertEquals(5, recordedCommands.size());
    }
}
