package com.narvalo.photoservice.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * A named set of users, managed by admins. Tags are granted to groups, and a member of a group can see every item
 * carrying a tag granted to it. The name is unique case-insensitively.
 */
@Entity
@Table(name = "user_groups")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
public class UserGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @ManyToMany
    @JoinTable(name = "user_group_members",
            joinColumns = @JoinColumn(name = "group_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<User> members = new HashSet<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    public UserGroup(Long id, String name, String description, Set<User> members) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.members = members != null ? members : new HashSet<>();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof UserGroup other && id != null && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return UserGroup.class.hashCode();
    }
}
