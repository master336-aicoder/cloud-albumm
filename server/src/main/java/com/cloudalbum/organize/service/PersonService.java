package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.domain.PersonAsset;
import com.cloudalbum.organize.repository.PersonAssetRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PersonService {

    private final PersonRepository personRepository;
    private final PersonAssetRepository personAssetRepository;
    private final ApplicationEventPublisher events;

    public List<OrgDtos.PersonItem> list(Long libraryId) {
        List<Person> people = libraryId == null ? personRepository.findAll()
                : personRepository.findByLibraryIdOrderByIdAsc(libraryId);
        return people.stream().map(this::toItem).toList();
    }

    @Transactional
    public OrgDtos.PersonItem rename(Long id, String name, Long actorId) {
        Person person = getEntity(id);
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "人物名称不能为空");
        }
        boolean duplicated = personRepository.findByLibraryIdAndNameIgnoreCase(person.getLibraryId(), trimmed)
                .stream().anyMatch(p -> !p.getId().equals(id));
        if (duplicated) {
            throw new BizException(ErrorCode.ORG_006);
        }
        person.setName(trimmed);
        personRepository.save(person);
        events.publishEvent(AuditEvent.of(actorId, "PERSON_RENAME", "PERSON", id));
        return toItem(person);
    }

    @Transactional
    public OrgDtos.PersonItem merge(Long sourceId, Long targetId, Long actorId) {
        if (sourceId.equals(targetId)) {
            throw new BizException(ErrorCode.COM_002, "不能合并到自身");
        }
        Person source = getEntity(sourceId);
        Person target = getEntity(targetId);
        if (!source.getLibraryId().equals(target.getLibraryId())) {
            throw new BizException(ErrorCode.COM_002, "人物必须属于同一媒体库");
        }
        for (PersonAsset link : personAssetRepository.findByPersonId(sourceId)) {
            boolean exists = personAssetRepository.findByPersonId(targetId).stream()
                    .anyMatch(l -> l.getAssetId().equals(link.getAssetId()));
            if (!exists) {
                PersonAsset moved = new PersonAsset();
                moved.setPersonId(targetId);
                moved.setAssetId(link.getAssetId());
                moved.setConfidence(link.getConfidence());
                personAssetRepository.save(moved);
            }
        }
        personAssetRepository.deleteByPersonId(sourceId);
        if (target.getCoverAssetId() == null) {
            target.setCoverAssetId(source.getCoverAssetId());
        }
        target.setFaceCount((int) personAssetRepository.countByPersonId(targetId));
        personRepository.save(target);
        personRepository.delete(source);
        events.publishEvent(AuditEvent.of(actorId, "PERSON_MERGE", "PERSON", targetId));
        return toItem(target);
    }

    public Person getEntity(Long id) {
        return personRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.COM_005, "人物不存在"));
    }

    private OrgDtos.PersonItem toItem(Person person) {
        String cover = person.getCoverAssetId() == null ? null
                : "/api/v1/assets/" + person.getCoverAssetId() + "/thumb?size=s";
        return new OrgDtos.PersonItem(person.getId(), person.getName(), person.getLibraryId(),
                person.getCoverAssetId(), (int) personAssetRepository.countByPersonId(person.getId()), cover);
    }
}