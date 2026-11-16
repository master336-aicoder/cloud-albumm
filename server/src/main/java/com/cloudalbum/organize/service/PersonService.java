package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.FloatVectorCodec;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Face;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.domain.PersonAsset;
import com.cloudalbum.organize.repository.FaceRepository;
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
    private final FaceRepository faceRepository;
    private final ApplicationEventPublisher events;

    public List<OrgDtos.PersonItem> list(Long libraryId) {
        return list(libraryId, false, false);
    }

    public List<OrgDtos.PersonItem> list(Long libraryId, boolean includeHidden, boolean includeExcluded) {
        List<Person> people = libraryId == null ? personRepository.findAll()
                : personRepository.findByLibraryIdOrderByIdAsc(libraryId);
        return people.stream()
                .filter(person -> includeHidden || !person.isHidden())
                .filter(person -> includeExcluded || !person.isExcluded())
                .map(this::toItem)
                .toList();
    }

    @Transactional
    public OrgDtos.PersonItem rename(Long id, String name, Long actorId) {
        return update(id, new OrgDtos.UpdatePersonRequest(name, null, null), actorId);
    }

    @Transactional
    public OrgDtos.PersonItem update(Long id, OrgDtos.UpdatePersonRequest request, Long actorId) {
        Person person = getEntity(id);
        if (request.name() != null && !request.name().isBlank()) {
            String trimmed = request.name().trim();
            boolean duplicated = personRepository.findByLibraryIdAndNameIgnoreCase(person.getLibraryId(), trimmed)
                    .stream().anyMatch(p -> !p.getId().equals(id));
            if (duplicated) {
                throw new BizException(ErrorCode.ORG_006);
            }
            person.setName(trimmed);
        }
        if (request.hidden() != null) {
            person.setHidden(request.hidden());
        }
        if (request.excluded() != null) {
            person.setExcluded(request.excluded());
        }
        personRepository.save(person);
        events.publishEvent(AuditEvent.of(actorId, "PERSON_UPDATE", "PERSON", id));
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
        for (Face face : faceRepository.findByPersonIdOrderByIdAsc(sourceId)) {
            face.setPersonId(targetId);
            faceRepository.save(face);
        }
        if (target.getCoverAssetId() == null) {
            target.setCoverAssetId(source.getCoverAssetId());
        }
        recompute(target);
        personRepository.delete(source);
        events.publishEvent(AuditEvent.of(actorId, "PERSON_MERGE", "PERSON", targetId));
        return toItem(target);
    }

    public Person getEntity(Long id) {
        return personRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.COM_005, "人物不存在"));
    }

    public void recompute(Person person) {
        List<Face> faces = faceRepository.findByPersonIdOrderByIdAsc(person.getId());
        if (faces.isEmpty()) {
            person.setFaceCount(0);
            person.setCentroid(null);
            person.setNeedsReviewCount(0);
            personRepository.save(person);
            return;
        }
        float[] sum = null;
        int count = 0;
        for (Face face : faces) {
            float[] vector = FloatVectorCodec.decode(face.getEmbedding());
            if (vector == null) {
                continue;
            }
            if (sum == null) {
                sum = new float[vector.length];
            }
            for (int i = 0; i < vector.length; i++) {
                sum[i] += vector[i];
            }
            count++;
        }
        if (sum != null && count > 0) {
            for (int i = 0; i < sum.length; i++) {
                sum[i] /= count;
            }
            person.setCentroid(FloatVectorCodec.encode(FloatVectorCodec.normalize(sum)));
        }
        person.setFaceCount(faces.size());
        person.setNeedsReviewCount((int) faces.stream().filter(Face::isNeedsReview).count());
        personRepository.save(person);
    }

    private OrgDtos.PersonItem toItem(Person person) {
        String cover = person.getCoverAssetId() == null ? null
                : "/api/v1/assets/" + person.getCoverAssetId() + "/thumb?size=s";
        return new OrgDtos.PersonItem(person.getId(), person.getName(), person.getLibraryId(),
                person.getCoverAssetId(), (int) personAssetRepository.countByPersonId(person.getId()), cover,
                (int) faceRepository.countByPersonId(person.getId()), person.isHidden(), person.isExcluded(),
                person.getNeedsReviewCount());
    }
}