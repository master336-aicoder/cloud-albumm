package com.cloudalbum.ai.face;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.common.util.FloatVectorCodec;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Face;
import com.cloudalbum.organize.domain.FaceFeedback;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.repository.FaceFeedbackRepository;
import com.cloudalbum.organize.repository.FaceRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 人脸聚类编排：任务提交、资产人脸查询、拆分/重置。 */
@Service
@RequiredArgsConstructor
public class FaceService {

    private final ModelRegistry registry;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;
    private final LibraryRepository libraryRepository;
    private final FaceRepository faceRepository;
    private final PersonRepository personRepository;
    private final FaceFeedbackRepository feedbackRepository;

    public FaceDtos.TaskResponse index(Long userId, FaceDtos.FaceIndexRequest request) {
        Library library = requireLibrary(request.libraryId());
        if (!registry.available()) {
            throw new BizException(ErrorCode.COM_006, "人脸模型未安装，请先运行 scripts/fetch-face-models");
        }
        List<Long> assetIds = request.assetIds() == null ? List.of() : request.assetIds();
        Map<String, Object> payload = new HashMap<>();
        payload.put("assetIds", assetIds);
        String key = "face-index:" + library.getId() + ":" + (assetIds.isEmpty() ? "all" : assetIds.hashCode()) + ":"
                + Instant.now().getEpochSecond() / 60;
        TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                TaskType.FACE_INDEX, library.getId(), null, payload, key, userId));
        return new FaceDtos.TaskResponse(ref.taskId(), ref.status());
    }

    public FaceDtos.TaskResponse cluster(Long userId, FaceDtos.FaceClusterRequest request) {
        Library library = requireLibrary(request.libraryId());
        double threshold = request.threshold() == null ? 0.45 : Math.max(0.35, Math.min(0.55, request.threshold()));
        boolean full = Boolean.TRUE.equals(request.full());
        Map<String, Object> payload = Map.of("threshold", threshold, "full", full);
        String key = "face-cluster:" + library.getId() + ":" + threshold + ":" + full;
        TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                TaskType.FACE_CLUSTER, library.getId(), null, payload, key, userId));
        return new FaceDtos.TaskResponse(ref.taskId(), ref.status());
    }

    public List<FaceDtos.FaceItem> facesOfAsset(Long assetId) {
        List<Face> faces = faceRepository.findByAssetIdOrderByIdAsc(assetId);
        Map<Long, String> names = new HashMap<>();
        for (Person person : personRepository.findAllById(
                faces.stream().map(Face::getPersonId).filter(id -> id != null).distinct().toList())) {
            names.put(person.getId(), person.getName());
        }
        return faces.stream().map(face -> new FaceDtos.FaceItem(
                face.getId(), face.getAssetId(), face.getBboxX(), face.getBboxY(), face.getBboxW(), face.getBboxH(),
                face.getScore() == null ? 0 : face.getScore().doubleValue(),
                face.getPersonId(), names.get(face.getPersonId()), face.getModelVersion(), face.isNeedsReview()
        )).toList();
    }

    @Transactional
    public OrgDtos.PersonItem split(Long personId, List<Long> faceIds, Long actorId) {
        Person source = personRepository.findById(personId)
                .orElseThrow(() -> new BizException(ErrorCode.ORG_003));
        if (faceIds == null || faceIds.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "faceIds 不能为空");
        }
        Person target = new Person();
        target.setLibraryId(source.getLibraryId());
        target.setClusterKey(UUID.randomUUID().toString().replace("-", ""));
        target.setModelVersion(source.getModelVersion());
        Person created = personRepository.save(target);

        List<Long> moved = new ArrayList<>();
        for (Long faceId : faceIds) {
            faceRepository.findById(faceId)
                    .filter(face -> face.getPersonId() != null && face.getPersonId().equals(personId))
                    .ifPresent(face -> {
                        face.setPersonId(created.getId());
                        face.setNeedsReview(false);
                        faceRepository.save(face);
                        moved.add(face.getId());
                    });
        }
        if (moved.isEmpty()) {
            personRepository.delete(created);
            throw new BizException(ErrorCode.COM_002, "未找到属于该人物的人脸");
        }
        recompute(source);
        recompute(created);
        FaceFeedback feedback = new FaceFeedback();
        feedback.setLibraryId(source.getLibraryId());
        feedback.setPersonA(source.getId());
        feedback.setPersonB(created.getId());
        feedback.setKind("CANNOT_LINK");
        feedback.setSource("USER");
        feedbackRepository.save(feedback);
        return new OrgDtos.PersonItem(created.getId(), created.getName(), created.getLibraryId(),
                created.getCoverAssetId(), 0, null, created.getFaceCount(), created.isHidden(), created.isExcluded(),
                created.getNeedsReviewCount());
    }

    @Transactional
    public void reset(Long personId) {
        Person person = personRepository.findById(personId)
                .orElseThrow(() -> new BizException(ErrorCode.ORG_003));
        for (Face face : faceRepository.findByPersonIdOrderByIdAsc(personId)) {
            face.setPersonId(null);
            face.setNeedsReview(false);
            faceRepository.save(face);
        }
        personRepository.delete(person);
    }

    private void recompute(Person person) {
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

    private Library requireLibrary(Long libraryId) {
        if (libraryId == null) {
            throw new BizException(ErrorCode.COM_002, "libraryId 不能为空");
        }
        return libraryRepository.findById(libraryId).orElseThrow(() -> new BizException(ErrorCode.LIB_001));
    }
}