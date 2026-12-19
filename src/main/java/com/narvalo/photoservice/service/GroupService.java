package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.GroupMembersRequestDto;
import com.narvalo.photoservice.dto.request.GroupRequestDto;
import com.narvalo.photoservice.dto.response.GroupResponseDto;

import java.util.List;

/** Admin management of groups and their members. Every method requires ADMIN (enforced by the URL rules). */
public interface GroupService {

    List<GroupResponseDto> getAllGroups();

    /** @throws com.narvalo.photoservice.exception.ResourceNotFoundException 404 if there is no such group */
    GroupResponseDto getGroup(Long id);

    /** @throws com.narvalo.photoservice.exception.DuplicateResourceException 409 if the name is taken */
    GroupResponseDto createGroup(GroupRequestDto request);

    /** Renames / re-describes a group. 404 if missing, 409 if the new name is taken by another group. */
    GroupResponseDto updateGroup(Long id, GroupRequestDto request);

    /** Replaces the member list. 404 if the group or any of the users doesn't exist. */
    GroupResponseDto setMembers(Long id, GroupMembersRequestDto request);

    /** Deletes the group and its memberships (users are kept). 404 if missing. */
    void deleteGroup(Long id);
}
