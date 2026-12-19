package com.narvalo.photoservice.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/** A group with its members, sorted by display name. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupResponseDto {

    private Long id;
    private String name;
    private String description;
    private List<GroupMemberResponseDto> members;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
