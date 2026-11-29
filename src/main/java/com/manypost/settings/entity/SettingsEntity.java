package com.manypost.settings.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "settings")
public class SettingsEntity {

    @Id
    private Integer id = 1;

    @Column(name = "posts_per_day", nullable = false)
    private int postsPerDay = 1;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "post_times", columnDefinition = "text[]", nullable = false)
    private List<String> postTimes = new ArrayList<>(List.of("19:00"));

    @Column(name = "today_override")
    private Integer todayOverride;

    @Column(name = "today_override_date")
    private LocalDate todayOverrideDate;

    @Column(name = "paused", nullable = false)
    private boolean paused = false;

    @Column(name = "brand_handle")
    private String brandHandle;

    @Column(name = "caption_language", nullable = false)
    private String captionLanguage = "en";

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "categories", columnDefinition = "text[]", nullable = false)
    private List<String> categories = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "genders", columnDefinition = "text[]", nullable = false)
    private List<String> genders = new ArrayList<>(List.of("Women", "Men", "Kids", "Unisex"));

    @Column(name = "image_second", nullable = false, precision = 4, scale = 1)
    private BigDecimal imageSecond = BigDecimal.valueOf(2.0);

    @Column(name = "auto_publish", nullable = false)
    private boolean autoPublish = false;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "platforms_enabled", columnDefinition = "text[]", nullable = false)
    private List<String> platformsEnabled = new ArrayList<>(List.of("INSTAGRAM", "YOUTUBE", "FACEBOOK"));

    @Column(name = "report_time", nullable = false)
    private String reportTime = "21:30";

    @Column(name = "low_queue_threshold", nullable = false)
    private int lowQueueThreshold = 2;

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public int getPostsPerDay() {
        return postsPerDay;
    }

    public void setPostsPerDay(int postsPerDay) {
        this.postsPerDay = postsPerDay;
    }

    public List<String> getPostTimes() {
        return postTimes;
    }

    public void setPostTimes(List<String> postTimes) {
        this.postTimes = postTimes == null ? new ArrayList<>() : new ArrayList<>(postTimes);
    }

    public Integer getTodayOverride() {
        return todayOverride;
    }

    public void setTodayOverride(Integer todayOverride) {
        this.todayOverride = todayOverride;
    }

    public LocalDate getTodayOverrideDate() {
        return todayOverrideDate;
    }

    public void setTodayOverrideDate(LocalDate todayOverrideDate) {
        this.todayOverrideDate = todayOverrideDate;
    }

    public boolean isPaused() {
        return paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public String getBrandHandle() {
        return brandHandle;
    }

    public void setBrandHandle(String brandHandle) {
        this.brandHandle = brandHandle;
    }

    public String getCaptionLanguage() {
        return captionLanguage;
    }

    public void setCaptionLanguage(String captionLanguage) {
        this.captionLanguage = captionLanguage;
    }

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories == null ? new ArrayList<>() : new ArrayList<>(categories);
    }

    public List<String> getGenders() {
        return genders;
    }

    public void setGenders(List<String> genders) {
        this.genders = genders == null ? new ArrayList<>() : new ArrayList<>(genders);
    }

    public BigDecimal getImageSecond() {
        return imageSecond;
    }

    public void setImageSecond(BigDecimal imageSecond) {
        this.imageSecond = imageSecond;
    }

    public boolean isAutoPublish() {
        return autoPublish;
    }

    public void setAutoPublish(boolean autoPublish) {
        this.autoPublish = autoPublish;
    }

    public List<String> getPlatformsEnabled() {
        return platformsEnabled;
    }

    public void setPlatformsEnabled(List<String> platformsEnabled) {
        this.platformsEnabled = platformsEnabled == null ? new ArrayList<>() : new ArrayList<>(platformsEnabled);
    }

    public String getReportTime() {
        return reportTime;
    }

    public void setReportTime(String reportTime) {
        this.reportTime = reportTime;
    }

    public int getLowQueueThreshold() {
        return lowQueueThreshold;
    }

    public void setLowQueueThreshold(int lowQueueThreshold) {
        this.lowQueueThreshold = lowQueueThreshold;
    }
}
