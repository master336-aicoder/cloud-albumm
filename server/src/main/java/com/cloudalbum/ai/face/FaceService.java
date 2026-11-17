package com.cloudalbum.ai.face;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Face;
import com.cloudalbum.organize.domain.FaceFeedback;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.repository.FaceFeedbackRepository;
import com.cloudalbum.organize.repository.FaceRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import com.cloudalbum.organize.service.PersonService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 人脸聚类编排：任务提交、资产人脸查询、拆分/重置。 */
@Service
@RequiredArgsConstructor
public class FaceService {

    private final FaceModelDiagnosticsService diagnostics;
    private final FaceOperationGuard guard;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;
    private final LibraryRepository libraryRepository;
    private final FaceRepository faceRepository;
    private final PersonRepository personRepository;
    private final FaceFeedbackRepository feedbackRepository;
    private final PersonService personService;

    public FaceDtos.TaskResponse index(Long userId, FaceDtos.FaceIndexRequest request) {
        Library library = requireLibrary(request.libraryId());
        guard.assertIndexAllowed();
        if (!diagnostics.ready()) {
            throw new BizException(ErrorCode.COM_006,
                    "人脸模型不可用（原因：" + diagnostics.reason() + "）。请执行 pwsh scripts/fetch-face-models.ps1，目标目录 "
                            + diagnostics.dirAlias() + "；或在系统设置重载引擎后再试；安装后需重启后端");
        }
        List<Long> assetIds = request.assetIds() == null ? List.of() : request.assetIds();
        Map<String, Object> payload = new HashMap<>();
        payload.put("assetIds", assetIds);
        String key = "face-index:" + library.getId() + ":" + (assetIds.isEmpty() ? "all" : assetIds.hashCode()) + ":"
                + Instant.now().getEpochSecond() / 60;
        TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                TaskType.FACE_INDEX, library.getId(), null, payload, key, userId));
        return new FaceDtos.TaskResponse(ref.taskId(), ref.status(), null);
    }

    public FaceDtos.TaskResponse cluster(Long userId, FaceDtos.FaceClusterRequest request) {
        Library library = requireLibrary(request.libraryId());
        if (faceRepository.countByLibraryId(library.getId()) == 0) {
            throw new BizException(ErrorCode.COM_002, "暂无可聚类人脸，请先完成人物识别");
        }
        double threshold = request.threshold() == null ? 0.45 : Math.max(0.35, Math.min(0.55, request.threshold()));
        boolean full = Boolean.TRUE.equals(request.full());
        Map<String, Object> payload = Map.of("threshold", threshold, "full", full);
        String baseKey = clusterKey(library.getId(), threshold, full);
        TaskSubmitter submitter = taskSubmitterProvider.getObject();
        boolean force = Boolean.TRUE.equals(request.force());
        if (!force) {
            Optional<TaskSubmitter.TaskRef> existing = submitter.findByIdempotencyKey(baseKey);
            if (existing.isPresent()) {
                return new FaceDtos.TaskResponse(existing.get().taskId(), existing.get().status(), true);
            }
        }
        String key = force ? baseKey + ":" + UUID.randomUUID().toString().substring(0, 8) : baseKey;
        TaskSubmitter.TaskRef ref = submitter.submit(TaskSpec.of(
                TaskType.FACE_CLUSTER, library.getId(), null, payload, key, userId));
        return new FaceDtos.TaskResponse(ref.taskId(), ref.status(), false);
    }

    private static String clusterKey(Long libraryId, double threshold, boolean full) {
        return "face-cluster:" + libraryId + ":" + threshold + ":" + full;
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
        personService.recompute(source);
        personService.recompute(created);
        FaceFeedback feedback = new FaceFeedback();
        feedback.setLibraryId(source.getLibraryId());
        feedback.setPersonA(source.getId());
        feedback.setPersonB(created.getId());
        feedback.setKind("CANNOT_LINK");
        feedback.setSource("USER");
        feedbackRepository.save(feedback);
        return personService.toItem(created);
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

    private Library requireLibrary(Long libraryId) {
        if (libraryId == null) {
            throw new BizException(ErrorCode.COM_002, "libraryId 不能为空");
        }
        return libraryRepository.findById(libraryId).orElseThrow(() -> new BizException(ErrorCode.LIB_001));
    }
}