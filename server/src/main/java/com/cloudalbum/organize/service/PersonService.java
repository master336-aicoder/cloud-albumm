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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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

    /**
     * 重算人物的人脸统计、中心向量，并同步 person_asset 关联与封面。
     * person_asset 是人脸聚类的派生数据：人脸归属变化后必须重建，否则人物详情（按 person_asset 过滤）为空。
     */
    @Transactional
    public void recompute(Person person) {
        List<Face> faces = faceRepository.findByPersonIdOrderByIdAsc(person.getId());
        applyStats(person, faces);
        LinkedHashMap<Long, BigDecimal> byAsset = distinctAssets(faces);
        personAssetRepository.deleteByPersonId(person.getId());
        personAssetRepository.flush();
        if (!byAsset.isEmpty()) {
            List<PersonAsset> links = new ArrayList<>(byAsset.size());
            byAsset.forEach((assetId, score) -> links.add(link(person.getId(), assetId, score)));
            personAssetRepository.saveAll(links);
        }
        applyCover(person, byAsset.keySet());
        personRepository.save(person);
    }

    /**
     * 按媒体库批量重建 person_asset / face_count / needs_review / cover。
     * 人脸索引或聚类结束后调用一次，避免逐人物多次往返。
     */
    @Transactional
    public void syncLibrary(Long libraryId) {
        List<Person> people = personRepository.findByLibraryIdOrderByIdAsc(libraryId);
        if (people.isEmpty()) {
            return;
        }
        Map<Long, List<Face>> byPerson = faceRepository.findByLibraryIdOrderByIdAsc(libraryId).stream()
                .filter(face -> face.getPersonId() != null)
                .collect(Collectors.groupingBy(Face::getPersonId));

        personAssetRepository.deleteByPersonIdIn(people.stream().map(Person::getId).toList());
        personAssetRepository.flush();

        List<PersonAsset> links = new ArrayList<>();
        for (Person person : people) {
            List<Face> faces = byPerson.getOrDefault(person.getId(), List.of());
            applyStats(person, faces);
            LinkedHashMap<Long, BigDecimal> byAsset = distinctAssets(faces);
            byAsset.forEach((assetId, score) -> links.add(link(person.getId(), assetId, score)));
            applyCover(person, byAsset.keySet());
        }
        personRepository.saveAll(people);
        personAssetRepository.saveAll(links);
    }

    private void applyStats(Person person, List<Face> faces) {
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
        } else {
            person.setCentroid(null);
        }
        person.setFaceCount(faces.size());
        person.setNeedsReviewCount((int) faces.stream().filter(Face::isNeedsReview).count());
    }

    private static LinkedHashMap<Long, BigDecimal> distinctAssets(List<Face> faces) {
        LinkedHashMap<Long, BigDecimal> byAsset = new LinkedHashMap<>();
        for (Face face : faces) {
            byAsset.putIfAbsent(face.getAssetId(), face.getScore());
        }
        return byAsset;
    }

    private static PersonAsset link(Long personId, Long assetId, BigDecimal score) {
        PersonAsset link = new PersonAsset();
        link.setPersonId(personId);
        link.setAssetId(assetId);
        link.setConfidence(score == null ? null : score.setScale(3, RoundingMode.HALF_UP));
        return link;
    }

    private static void applyCover(Person person, Set<Long> assetIds) {
        Long cover = person.getCoverAssetId();
        if (cover != null && assetIds.contains(cover)) {
            return;
        }
        person.setCoverAssetId(assetIds.isEmpty() ? null : assetIds.iterator().next());
    }

    public OrgDtos.PersonItem toItem(Person person) {
        String cover = person.getCoverAssetId() == null ? null
                : "/api/v1/assets/" + person.getCoverAssetId() + "/thumb?size=s";
        return new OrgDtos.PersonItem(person.getId(), person.getName(), person.getLibraryId(),
                person.getCoverAssetId(), (int) personAssetRepository.countByPersonId(person.getId()), cover,
                (int) faceRepository.countByPersonId(person.getId()), person.isHidden(), person.isExcluded(),
                person.getNeedsReviewCount());
    }
}