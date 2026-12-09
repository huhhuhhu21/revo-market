
package com.revo.backend.listing.entity;

import com.revo.backend.auth.entity.User;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "listing_moderations")
public class ListingModeration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "listing_id", nullable = false)
    private ProductListing listing;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "admin_id", nullable = false)
    private User admin;

    @Column(name = "action", nullable = false, length = 16)
    private String action;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected ListingModeration() {}

    public static ListingModeration hide(
            ProductListing listing,
            User admin,
            String reason,
            LocalDateTime now
    ) {
        ListingModeration moderation = new ListingModeration();
        moderation.listing = listing;
        moderation.admin = admin;
        moderation.action = "HIDE";
        moderation.reason = reason;
        moderation.createdAt = now;
        return moderation;
    }

    public static ListingModeration unhide(
            ProductListing listing,
            User admin,
            String reason,
            LocalDateTime now
    ) {
        ListingModeration moderation = new ListingModeration();
        moderation.listing = listing;
        moderation.admin = admin;
        moderation.action = "UNHIDE";
        moderation.reason = reason;
        moderation.createdAt = now;
        return moderation;
    }

    public Long getId() { return id; }
    public ProductListing getListing() { return listing; }
    public User getAdmin() { return admin; }
    public String getAction() { return action; }
    public String getReason() { return reason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
