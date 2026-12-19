package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

/** Replaces a group's members with exactly these users. An empty set removes everyone. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupMembersRequestDto {

    @NotNull(message = "userIds is required")
    private Set<@NotNull(message = "userIds must not contain null") Long> userIds;
}
