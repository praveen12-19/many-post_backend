package com.manypost.telegram.service;

import com.manypost.common.domain.VideoStatus;
import com.manypost.common.exception.NotFoundException;
import com.manypost.common.exception.ValidationException;
import com.manypost.product.service.DraftService;
import com.manypost.scheduler.entity.PostRunEntity;
import com.manypost.scheduler.repository.PostRunRepository;
import com.manypost.settings.dto.SettingsResponse;
import com.manypost.settings.entity.SettingsEntity;
import com.manypost.settings.service.SettingsService;
import com.manypost.telegram.client.TelegramGateway;
import com.manypost.telegram.dto.TelegramDtos.TelegramCallbackQuery;
import com.manypost.telegram.dto.TelegramDtos.TelegramMessage;
import com.manypost.telegram.dto.TelegramDtos.TelegramUpdate;
import com.manypost.telegram.port.PostingTrigger;
import com.manypost.telegram.port.ReportTrigger;
import com.manypost.video.dto.VideoResponse;
import com.manypost.video.entity.VideoEntity;
import com.manypost.video.repository.VideoRepository;
import com.manypost.video.service.VideoService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class TelegramUpdateHandler {

    private static final Logger log = LoggerFactory.getLogger(TelegramUpdateHandler.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final TelegramGateway telegram;
    private final SettingsService settingsService;
    private final VideoRepository videoRepository;
    private final VideoService videoService;
    private final DraftService draftService;
    private final PostRunRepository postRunRepository;
    private final PostingTrigger postingTrigger;
    private final ReportTrigger reportTrigger;
    private final Clock clock;

    public TelegramUpdateHandler(
            TelegramGateway telegram,
            SettingsService settingsService,
            VideoRepository videoRepository,
            VideoService videoService,
            DraftService draftService,
            PostRunRepository postRunRepository,
            PostingTrigger postingTrigger,
            ReportTrigger reportTrigger,
            Clock clock
    ) {
        this.telegram = telegram;
        this.settingsService = settingsService;
        this.videoRepository = videoRepository;
        this.videoService = videoService;
        this.draftService = draftService;
        this.postRunRepository = postRunRepository;
        this.postingTrigger = postingTrigger;
        this.reportTrigger = reportTrigger;
        this.clock = clock;
    }

    public void handle(TelegramUpdate update) {
        if (update == null || !telegram.isConfigured()) {
            return;
        }
        String ownerChatId = telegram.ownerChatId();
        if (!StringUtils.hasText(ownerChatId)) {
            return;
        }

        if (update.callbackQuery() != null) {
            handleCallback(update.callbackQuery(), ownerChatId);
            return;
        }

        TelegramMessage message = update.message();
        if (message == null || message.chat() == null || !StringUtils.hasText(message.text())) {
            return;
        }
        if (!ownerChatId.equals(String.valueOf(message.chat().id()))) {
            return;
        }

        handleCommand(message.text().trim(), ownerChatId);
    }

    private void handleCommand(String rawText, String chatId) {
        String[] tokens = rawText.split("\\s+");
        if (tokens.length == 0) {
            return;
        }
        String command = tokens[0];
        int atIdx = command.indexOf('@');
        if (atIdx > 0) {
            command = command.substring(0, atIdx);
        }
        command = command.toLowerCase();

        try {
            switch (command) {
                case "/start", "/help" -> telegram.sendMessage(chatId, helpText());
                case "/posts" -> handlePosts(tokens, chatId);
                case "/times" -> handleTimes(tokens, chatId);
                case "/today" -> handleToday(tokens, chatId);
                case "/queue" -> handleQueue(chatId);
                case "/pause" -> {
                    settingsService.pause();
                    telegram.sendMessage(chatId, "Scheduled posting paused. Use /resume to continue.");
                }
                case "/resume" -> {
                    settingsService.resume();
                    telegram.sendMessage(chatId, "Scheduled posting resumed.");
                }
                case "/skip" -> handleSkip(chatId);
                case "/postnow" -> telegram.sendMessage(chatId, postingTrigger.triggerPostNow());
                case "/autopost" -> handleAutoPost(tokens, chatId);
                case "/report" -> telegram.sendMessage(chatId, reportTrigger.sendReportNow());
                case "/insights" -> telegram.sendMessage(chatId, reportTrigger.sendLowViewInsightsNow());
                case "/brand" -> handleBrand(tokens, rawText, chatId);
                case "/status" -> handleStatus(chatId);
                default -> telegram.sendMessage(chatId, "Unknown command. Send /help to see available commands.");
            }
        } catch (ValidationException | NotFoundException ex) {
            telegram.sendMessage(chatId, "Error: " + ex.getMessage());
        } catch (Exception ex) {
            log.warn("Telegram command {} failed: {}", command, ex.getMessage());
            telegram.sendMessage(chatId, "Command failed. Please try again.");
        }
    }

    private void handlePosts(String[] tokens, String chatId) {
        if (tokens.length != 2) {
            telegram.sendMessage(chatId, "Usage: /posts <1-5>");
            return;
        }
        int count = parseInt(tokens[1], "Posts count must be a number between 1 and 5");
        SettingsResponse updated = settingsService.setPostsPerDay(count);
        telegram.sendMessage(chatId, "Updated default to " + updated.postsPerDay()
                + " posts/day at " + String.join(", ", updated.postTimes()) + " IST.");
    }

    private void handleTimes(String[] tokens, String chatId) {
        if (tokens.length < 2) {
            telegram.sendMessage(chatId, "Usage: /times 12:00 17:00 20:30");
            return;
        }
        List<String> times = Arrays.asList(Arrays.copyOfRange(tokens, 1, tokens.length));
        SettingsResponse updated = settingsService.setPostTimes(times);
        telegram.sendMessage(chatId, "Updated post times to: "
                + String.join(", ", updated.postTimes()) + " IST.");
    }

    private void handleToday(String[] tokens, String chatId) {
        if (tokens.length != 2) {
            telegram.sendMessage(chatId, "Usage: /today <0-5>");
            return;
        }
        int count = parseInt(tokens[1], "Today's count must be a number between 0 and 5");
        List<String> slots = settingsService.setTodayOverride(count);
        if (slots.isEmpty()) {
            telegram.sendMessage(chatId, "Today's override set to " + count + ". No remaining slots today.");
        } else {
            telegram.sendMessage(chatId, "Today's override set to " + count
                    + " post(s). Today's slots: " + String.join(", ", slots) + " IST.");
        }
    }

    private void handleQueue(String chatId) {
        List<VideoEntity> approved = videoRepository.findByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        SettingsEntity settings = settingsService.getEntity();
        String nextSlot = findNextSlot(settings).orElse("No remaining slot today");
        if (approved.isEmpty()) {
            telegram.sendMessage(chatId, "Approved queue is empty (0 videos).\nNext slot: " + nextSlot);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Approved queue: ").append(approved.size()).append(" video(s)\n");
        sb.append("Next slot: ").append(nextSlot).append("\n\n");
        int limit = Math.min(10, approved.size());
        for (int i = 0; i < limit; i++) {
            VideoEntity v = approved.get(i);
            String title = displayEntityTitle(v);
            sb.append(i + 1).append(". ").append(title).append("\n");
        }
        if (approved.size() > limit) {
            sb.append("... and ").append(approved.size() - limit).append(" more");
        }
        telegram.sendMessage(chatId, sb.toString().trim());
    }

    private void handleSkip(String chatId) {
        Optional<VideoEntity> next = videoRepository.findFirstByStatusOrderByQueuePositionAscCreatedAtAsc(VideoStatus.APPROVED);
        if (next.isEmpty()) {
            telegram.sendMessage(chatId, "Approved queue is empty; nothing to skip.");
            return;
        }
        VideoEntity target = next.get();
        String name = displayEntityTitle(target);
        videoService.skipVideo(target.getId());
        long remaining = videoRepository.countByStatus(VideoStatus.APPROVED);
        telegram.sendMessage(chatId, "Skipped \"" + name + "\". Remaining approved queue: " + remaining + ".");
    }

    private void handleAutoPost(String[] tokens, String chatId) {
        if (tokens.length != 2 || (!"on".equalsIgnoreCase(tokens[1]) && !"off".equalsIgnoreCase(tokens[1]))) {
            telegram.sendMessage(chatId, "Usage: /autopost on | /autopost off");
            return;
        }
        boolean enable = "on".equalsIgnoreCase(tokens[1]);
        settingsService.setAutoPublish(enable);
        telegram.sendMessage(chatId, "Auto Post is now " + (enable ? "ON" : "OFF") + ".");
    }

    private void handleBrand(String[] tokens, String rawText, String chatId) {
        if (tokens.length < 2) {
            telegram.sendMessage(chatId, "Usage: /brand @yourhandle (or /brand clear)");
            return;
        }
        String arg = rawText.substring(tokens[0].length()).trim();
        if ("clear".equalsIgnoreCase(arg) || "-".equals(arg)) {
            settingsService.setBrandHandle(null);
            telegram.sendMessage(chatId, "Cleared brand handle.");
            return;
        }
        SettingsResponse updated = settingsService.setBrandHandle(arg);
        telegram.sendMessage(chatId, "Brand handle updated to: " + updated.brandHandle());
    }

    private void handleStatus(String chatId) {
        SettingsEntity settings = settingsService.getEntity();
        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        List<String> todaySlots = settingsService.computeTodaySlots(settings, todayIst, nowIst);
        String nextSlot = findNextSlot(settings).orElse("None remaining today");

        long approvedCount = videoRepository.countByStatus(VideoStatus.APPROVED);
        long draftCount = videoRepository.countByStatus(VideoStatus.DRAFT);
        Optional<PostRunEntity> lastRun = postRunRepository.findFirstByOrderByCreatedAtDesc();

        StringBuilder sb = new StringBuilder();
        sb.append("Status: ").append(settings.isPaused() ? "PAUSED" : "RUNNING").append("\n");
        sb.append("Auto Post: ").append(settings.isAutoPublish() ? "ON" : "OFF").append("\n");
        sb.append("Posts/day: ").append(settings.getPostsPerDay()).append("\n");
        sb.append("Today's slots (IST): ").append(todaySlots.isEmpty() ? "None" : String.join(", ", todaySlots)).append("\n");
        sb.append("Next slot (IST): ").append(nextSlot).append("\n");
        sb.append("Queue (APPROVED): ").append(approvedCount).append("\n");
        sb.append("Drafts (DRAFT): ").append(draftCount).append("\n");
        sb.append("Brand: ").append(StringUtils.hasText(settings.getBrandHandle()) ? settings.getBrandHandle() : "-").append("\n");
        sb.append("Platforms: ").append(String.join(", ", settings.getPlatformsEnabled())).append("\n");
        if (lastRun.isPresent()) {
            PostRunEntity run = lastRun.get();
            sb.append("Last run: ").append(run.getRunDate()).append(" ").append(run.getSlot())
                    .append(" (").append(run.getStatus()).append(")");
        } else {
            sb.append("Last run: None yet");
        }
        telegram.sendMessage(chatId, sb.toString());
    }

    private void handleCallback(TelegramCallbackQuery callback, String ownerChatId) {
        if (callback.message() == null || callback.message().chat() == null) {
            return;
        }
        if (!ownerChatId.equals(String.valueOf(callback.message().chat().id()))) {
            return;
        }
        String data = callback.data();
        if (!StringUtils.hasText(data)) {
            return;
        }
        String[] parts = data.split(":");
        if (parts.length < 2) {
            return;
        }

        if ("sched".equals(parts[0])) {
            handleScheduleCallback(callback, ownerChatId, parts);
            return;
        }

        if (parts.length < 3 || !"draft".equals(parts[0])) {
            return;
        }

        try {
            switch (parts[1]) {
                case "approve" -> {
                    UUID videoId = UUID.fromString(parts[2]);
                    VideoResponse approved = draftService.approveDraft(videoId, null);
                    telegram.answerCallbackQuery(callback.id(), "Approved");
                    telegram.clearInlineKeyboard(ownerChatId, callback.message().messageId());
                    telegram.sendMessage(ownerChatId, "Approved \"" + displayTitle(approved)
                            + "\" -> Queue position #" + approved.queuePosition());
                }
                case "reject" -> {
                    UUID videoId = UUID.fromString(parts[2]);
                    VideoResponse rejected = draftService.rejectDraft(videoId);
                    telegram.answerCallbackQuery(callback.id(), "Rejected");
                    telegram.clearInlineKeyboard(ownerChatId, callback.message().messageId());
                    telegram.sendMessage(ownerChatId, "Rejected \"" + displayTitle(rejected) + "\".");
                }
                case "img" -> {
                    if (parts.length < 4) {
                        return;
                    }
                    int index = Integer.parseInt(parts[2]);
                    UUID videoId = UUID.fromString(parts[3]);
                    VideoResponse updated = draftService.selectCandidateFrame(videoId, index);
                    telegram.answerCallbackQuery(callback.id(), "Selected image " + index);
                    telegram.sendMessage(ownerChatId, "Selected image " + index
                            + " (" + updated.imageSecond() + "s) for \"" + displayTitle(updated) + "\".");
                }
                default -> telegram.answerCallbackQuery(callback.id(), "Unsupported action");
            }
        } catch (ValidationException | NotFoundException | IllegalArgumentException ex) {
            telegram.answerCallbackQuery(callback.id(), ex.getMessage());
            telegram.sendMessage(ownerChatId, "Action error: " + ex.getMessage());
        } catch (Exception ex) {
            log.warn("Telegram callback failed: {}", ex.getMessage());
            telegram.answerCallbackQuery(callback.id(), "Failed");
        }
    }

    private void handleScheduleCallback(TelegramCallbackQuery callback, String ownerChatId, String[] parts) {
        try {
            switch (parts[1]) {
                case "postnow" -> {
                    telegram.answerCallbackQuery(callback.id(), "Posting now...");
                    telegram.clearInlineKeyboard(ownerChatId, callback.message().messageId());
                    String result = postingTrigger.triggerPostNow();
                    telegram.sendMessage(ownerChatId, result);
                }
                case "autopost" -> {
                    if (parts.length < 3) {
                        telegram.answerCallbackQuery(callback.id(), "Invalid option");
                        return;
                    }
                    boolean enable = "on".equalsIgnoreCase(parts[2]);
                    settingsService.setAutoPublish(enable);
                    telegram.answerCallbackQuery(callback.id(), "Auto Post " + (enable ? "ON" : "OFF"));
                    telegram.clearInlineKeyboard(ownerChatId, callback.message().messageId());
                    telegram.sendMessage(ownerChatId, "Auto Post is now " + (enable ? "ON" : "OFF") + ".");
                }
                default -> telegram.answerCallbackQuery(callback.id(), "Unsupported action");
            }
        } catch (Exception ex) {
            log.warn("Schedule callback failed: {}", ex.getMessage());
            telegram.answerCallbackQuery(callback.id(), "Failed");
        }
    }

    private Optional<String> findNextSlot(SettingsEntity settings) {
        LocalDate todayIst = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        List<String> todaySlots = settingsService.computeTodaySlots(settings, todayIst, nowIst);
        return todaySlots.stream()
                .map(s -> LocalTime.parse(s.trim()))
                .filter(t -> !t.isBefore(nowIst))
                .sorted()
                .map(t -> t.format(TIME_FMT) + " IST")
                .findFirst();
    }

    private int parseInt(String raw, String message) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ValidationException(message);
        }
    }

    private String displayTitle(VideoResponse video) {
        if (StringUtils.hasText(video.productName())) {
            return video.productName();
        }
        return StringUtils.hasText(video.storageKey()) ? video.storageKey() : String.valueOf(video.id());
    }

    private String displayEntityTitle(VideoEntity video) {
        if (StringUtils.hasText(video.getProductName())) {
            return video.getProductName();
        }
        return StringUtils.hasText(video.getStorageKey()) ? video.getStorageKey() : String.valueOf(video.getId());
    }

    private String helpText() {
        return """
                Many Post Commands:
                /posts N - Set default posts/day (1-5)
                /times HH:MM ... - Set exact post times in IST
                /today N - Override today's post count (0-5)
                /queue - Show approved queue & next slot
                /pause - Pause scheduled posting
                /resume - Resume scheduled posting
                /skip - Skip next queued video
                /postnow - Post next queued video now
                /autopost on|off - Toggle scheduled Auto Post
                /report - Send analytics report now
                /insights - Send low-view diagnosis for all 3 platforms
                /brand @handle - Set brand mention handle
                /status - Show current status & last run
                /help - Show this help message""";
    }
}
