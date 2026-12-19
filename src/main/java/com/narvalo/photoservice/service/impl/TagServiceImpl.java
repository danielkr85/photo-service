package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.TagGrantsRequestDto;
import com.narvalo.photoservice.dto.request.TagRequestDto;
import com.narvalo.photoservice.dto.response.TagResponseDto;
import com.narvalo.photoservice.entity.Tag;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.exception.DuplicateResourceException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.TagMapper;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.TagRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.TagService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TagServiceImpl implements TagService {

    private final TagRepository tagRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;

    @Override
    public List<TagResponseDto> getAllTags() {
        return tagRepository.findAllByOrderByNameAsc().stream().map(TagMapper::toDto).toList();
    }

    @Override
    @Transactional
    public TagResponseDto createTag(TagRequestDto request) {
        String name = normalize(request.name());
        if (tagRepository.findByNameIgnoreCase(name).isPresent()) {
            throw new DuplicateResourceException("A tag named '" + name + "' already exists");
        }
        Tag tag = tagRepository.save(Tag.builder()
                .name(name)
                .createdBy(userRepository.getReferenceById(currentUser.id()))
                .build());
        log.info("Tag {} created by user {}", tag.getId(), currentUser.id());
        return TagMapper.toDto(tag);
    }

    @Override
    @Transactional
    public TagResponseDto renameTag(Long id, TagRequestDto request) {
        Tag tag = findTag(id);
        String name = normalize(request.name());
        if (tagRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw new DuplicateResourceException("A tag named '" + name + "' already exists");
        }
        tag.setName(name);
        return TagMapper.toDto(tag);
    }

    @Override
    @Transactional
    public void deleteTag(Long id) {
        tagRepository.delete(findTag(id)); // media_tags rows go with it (FK cascade)
        log.info("Tag {} deleted by admin {}", id, currentUser.id());
    }

    @Override
    @Transactional
    public TagResponseDto setGrants(Long id, TagGrantsRequestDto request) {
        Tag tag = findTag(id);
        Map<Long, UserGroup> groups = groupRepository.findAllById(request.groupIds()).stream()
                .collect(Collectors.toMap(UserGroup::getId, Function.identity()));
        for (Long groupId : request.groupIds()) {
            if (!groups.containsKey(groupId)) {
                throw new ResourceNotFoundException("Group not found with ID: " + groupId);
            }
        }
        Set<UserGroup> updated = new HashSet<>(groups.values());
        tag.getGroups().retainAll(updated);
        tag.getGroups().addAll(updated);
        log.info("Tag {} shared with groups {} by admin {}", id, request.groupIds(), currentUser.id());
        return TagMapper.toDto(tag);
    }

    private Tag findTag(Long id) {
        return tagRepository.findWithGroupsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tag not found with ID: " + id));
    }

    /** Trims and collapses inner whitespace so "Summer  2024 " and "Summer 2024" are the same tag. */
    private static String normalize(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }
}
