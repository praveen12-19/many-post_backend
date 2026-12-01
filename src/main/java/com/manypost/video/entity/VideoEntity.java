package com.manypost.video.entity;

import com.manypost.common.domain.VideoStatus;
import com.manypost.video.dto.CandidateImage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "videos")
public class VideoEntity {

    @Id
    private UUID id;

    @Column(name = "storage_key", nullable = false)
    private String storageKey;

    @Column(name = "public_url")
    private String publicUrl;

    @Column(name = "affiliate_link", nullable = false)
    private String affiliateLink;

    @Column(name = "note")
    private String note;

    @Column(name = "product_name")
    private String productName;

    @Column(name = "category")
    private String category;

    @Column(name = "gender")
    private String gender;

    @Column(name = "description")
    private String description;

    @Column(name = "image_key")
    private String imageKey;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "image_second", precision = 4, scale = 1)
    private BigDecimal imageSecond = BigDecimal.valueOf(2.0);

    @Column(name = "duration_sec", precision = 6, scale = 1)
    private BigDecimal durationSec;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private VideoStatus status;

    @Column(name = "queue_position")
    private Integer queuePosition;

    @Column(name = "website_product_id")
    private String websiteProductId;

    @Column(name = "website_product_url")
    private String websiteProductUrl;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "video_deleted_at")
    private Instant videoDeletedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "candidate_images", columnDefinition = "jsonb")
    private List<CandidateImage> candidateImages;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview = false;

    @Column(name = "ig_caption")
    private String igCaption;

    @Column(name = "fb_caption")
    private String fbCaption;

    @Column(name = "yt_title")
    private String ytTitle;

    @Column(name = "yt_description")
    private String ytDescription;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "yt_tags", columnDefinition = "jsonb")
    private List<String> ytTags;

    public List<CandidateImage> getCandidateImages() {
        return candidateImages;
    }

    public void setCandidateImages(List<CandidateImage> candidateImages) {
        this.candidateImages = candidateImages;
    }

    public boolean isNeedsReview() {
        return needsReview;
    }

    public void setNeedsReview(boolean needsReview) {
        this.needsReview = needsReview;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public String getPublicUrl() {
        return publicUrl;
    }

    public void setPublicUrl(String publicUrl) {
        this.publicUrl = publicUrl;
    }

    public String getAffiliateLink() {
        return affiliateLink;
    }

    public void setAffiliateLink(String affiliateLink) {
        this.affiliateLink = affiliateLink;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getImageKey() {
        return imageKey;
    }

    public void setImageKey(String imageKey) {
        this.imageKey = imageKey;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public BigDecimal getImageSecond() {
        return imageSecond;
    }

    public void setImageSecond(BigDecimal imageSecond) {
        this.imageSecond = imageSecond;
    }

    public BigDecimal getDurationSec() {
        return durationSec;
    }

    public void setDurationSec(BigDecimal durationSec) {
        this.durationSec = durationSec;
    }

    public VideoStatus getStatus() {
        return status;
    }

    public void setStatus(VideoStatus status) {
        this.status = status;
    }

    public Integer getQueuePosition() {
        return queuePosition;
    }

    public void setQueuePosition(Integer queuePosition) {
        this.queuePosition = queuePosition;
    }

    public String getWebsiteProductId() {
        return websiteProductId;
    }

    public void setWebsiteProductId(String websiteProductId) {
        this.websiteProductId = websiteProductId;
    }

    public String getWebsiteProductUrl() {
        return websiteProductUrl;
    }

    public void setWebsiteProductUrl(String websiteProductUrl) {
        this.websiteProductUrl = websiteProductUrl;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public void setPostedAt(Instant postedAt) {
        this.postedAt = postedAt;
    }

    public Instant getVideoDeletedAt() {
        return videoDeletedAt;
    }

    public void setVideoDeletedAt(Instant videoDeletedAt) {
        this.videoDeletedAt = videoDeletedAt;
    }

    public String getIgCaption() {
        return igCaption;
    }

    public void setIgCaption(String igCaption) {
        this.igCaption = igCaption;
    }

    public String getFbCaption() {
        return fbCaption;
    }

    public void setFbCaption(String fbCaption) {
        this.fbCaption = fbCaption;
    }

    public String getYtTitle() {
        return ytTitle;
    }

    public void setYtTitle(String ytTitle) {
        this.ytTitle = ytTitle;
    }

    public String getYtDescription() {
        return ytDescription;
    }

    public void setYtDescription(String ytDescription) {
        this.ytDescription = ytDescription;
    }

    public List<String> getYtTags() {
        return ytTags;
    }

    public void setYtTags(List<String> ytTags) {
        this.ytTags = ytTags;
    }
}
