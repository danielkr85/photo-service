package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.GroupMembersRequestDto;
import com.narvalo.photoservice.dto.request.GroupRequestDto;
import com.narvalo.photoservice.dto.response.GroupResponseDto;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.exception.DuplicateResourceException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.GroupMapper;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.GroupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class GroupServiceImpl implements GroupService {

    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;

    @Override
    public List<GroupResponseDto> getAllGroups() {
        return groupRepository.findAllByOrderByNameAsc().stream().map(GroupMapper::toResponse).toList();
    }

    @Override
    public GroupResponseDto getGroup(Long id) {
        return GroupMapper.toResponse(findGroup(id));
    }

    @Override
    @Transactional
    public GroupResponseDto createGroup(GroupRequestDto request) {
        String name = request.getName().strip();
        if (groupRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("A group named '" + name + "' already exists");
        }
        UserGroup saved = groupRepository.save(UserGroup.builder()
                .name(name)
                .description(blankToNull(request.getDescription()))
                .build());
        log.info("Group {} created by admin {}", saved.getId(), currentUser.id());
        return GroupMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public GroupResponseDto updateGroup(Long id, GroupRequestDto request) {
        UserGroup group = findGroup(id);
        String name = request.getName().strip();
        if (groupRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new DuplicateResourceException("A group named '" + name + "' already exists");
        }
        group.setName(name);
        group.setDescription(blankToNull(request.getDescription()));
        log.info("Group {} updated by admin {}", id, currentUser.id());
        return GroupMapper.toResponse(groupRepository.save(group));
    }

    @Override
    @Transactional
    public GroupResponseDto setMembers(Long id, GroupMembersRequestDto request) {
        UserGroup group = findGroup(id);
        List<User> users = userRepository.findAllById(request.getUserIds());
        if (users.size() != request.getUserIds().size()) {
            Set<Long> missing = new TreeSet<>(request.getUserIds());
            users.forEach(user -> missing.remove(user.getId()));
            throw new ResourceNotFoundException("User not found with ID: " + missing.iterator().next());
        }
        group.setMembers(new HashSet<>(users));
        log.info("Group {} now has {} members (set by admin {})", id, users.size(), currentUser.id());
        return GroupMapper.toResponse(groupRepository.save(group));
    }

    @Override
    @Transactional
    public void deleteGroup(Long id) {
        groupRepository.delete(findGroup(id));
        log.info("Group {} deleted by admin {}", id, currentUser.id());
    }

    private UserGroup findGroup(Long id) {
        return groupRepository.findWithMembersById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found with ID: " + id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
