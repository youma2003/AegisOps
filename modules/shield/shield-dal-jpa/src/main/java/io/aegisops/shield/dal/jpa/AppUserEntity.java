package io.aegisops.shield.dal.jpa;

import io.aegisops.shield.infra.AppUser;
import io.aegisops.shield.infra.Role;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One row of table app_user, with its roles in table user_role (V2__users_blocklist_anomalies_audit.sql).
 * Never leaves shield-dal-jpa: the rest of shield only sees the {@link AppUser} record.
 */
@Entity
@Table(name = "app_user")
public class AppUserEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 64)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private boolean enabled;

    /** Loaded with the user: login needs the roles to build the JWT. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_role", joinColumns = @JoinColumn(name = "user_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    private Set<Role> roles = new HashSet<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    /** Required by JPA. */
    protected AppUserEntity() {
    }

    /** A new row for a user that is not in the database yet. */
    static AppUserEntity newFrom(AppUser user) {
        AppUserEntity e = new AppUserEntity();
        e.id = user.id();
        e.copyFrom(user);
        return e;
    }

    /** Copies the editable fields; id, timestamps and version are managed by JPA. */
    void copyFrom(AppUser user) {
        this.username = user.username();
        this.passwordHash = user.passwordHash();
        this.enabled = user.enabled();
        // Same collection object, so Hibernate only writes the roles that changed.
        this.roles.clear();
        this.roles.addAll(user.roles());
    }

    /** Back to the record; its constructor re-checks every rule. */
    AppUser toRecord() {
        return new AppUser(id, username, passwordHash, enabled, roles.isEmpty() ? Set.of() : EnumSet.copyOf(roles));
    }
}
