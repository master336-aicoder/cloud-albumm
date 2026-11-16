package com.cloudalbum.ai.face;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.common.util.FloatVectorCodec;
import com.cloudalbum.organize.domain.Face;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.repository.FaceFeedbackRepository;
import com.cloudalbum.organize.repository.FaceRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import com.cloudalbum.organize.service.PersonService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 增量人脸聚类：只处理未分配 face，与 person 中心比较余弦相似度。
 * τ_in（默认 0.45）/ τ_amb = τ_in - 0.10；CANNOT_LINK 约束优先。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FaceClusterTaskHandler implements TaskHandler {

    private static final double DEFAULT_THRESHOLD = 0.45;
    private static final double AMBIGUOUS_MARGIN = 0.10;

    private final FaceRepository faceRepository;
    private final PersonRepository personRepository;
    private final FaceFeedbackRepository feedbackRepository;
    private final PersonService personService;

    @Override
    public TaskType type() {
        return TaskType.FACE_CLUSTER;
    }

    @Override
    public void handle(TaskContext context) {
        Long libraryId = context.libraryId();
        if (libraryId == null) {
            throw new IllegalStateException("FACE_CLUSTER requires libraryId");
        }
        double threshold = threshold(context);
        boolean full = Boolean.TRUE.equals(context.payload().get("full"));
        if (full) {
            resetUnnamed(libraryId);
        }

        List<Face> pending = faceRepository.findByLibraryIdAndPersonIdIsNullOrderByIdAsc(libraryId);
        List<Person> persons = new ArrayList<>(personRepository.findByLibraryIdOrderByIdAsc(libraryId));
        persons.removeIf(Person::isExcluded);
        Set<String> cannotLink = cannotLinkPairs(libraryId);

        int done = 0;
        int assigned = 0;
        int created = 0;
        for (Face face : pending) {
            if (context.isCancelled()) {
                return;
            }
            float[] vector = FloatVectorCodec.decode(face.getEmbedding());
            if (vector == null) {
                done++;
                continue;
            }
            Person best = null;
            double bestScore = -1;
            for (Person person : persons) {
                if (!personAllows(person, cannotLink)) {
                    continue;
                }
                double score = FloatVectorCodec.cosine(vector, FloatVectorCodec.decode(person.getCentroid()));
                if (score > bestScore) {
                    bestScore = score;
                    best = person;
                }
            }
            if (best != null && bestScore >= threshold) {
                face.setPersonId(best.getId());
                face.setNeedsReview(bestScore < threshold + AMBIGUOUS_MARGIN);
                updateCentroid(best, vector);
                assigned++;
            } else {
                Person person = new Person();
                person.setLibraryId(libraryId);
                person.setClusterKey(UUID.randomUUID().toString().replace("-", ""));
                person.setFaceCount(1);
                person.setCentroid(FloatVectorCodec.encode(FloatVectorCodec.normalize(vector)));
                person.setModelVersion(face.getModelVersion());
                person = personRepository.save(person);
                face.setPersonId(person.getId());
                face.setNeedsReview(false);
                persons.add(person);
                created++;
            }
            faceRepository.save(face);
            done++;
            if (done % 50 == 0) {
                context.progress(-1, done, pending.size());
            }
        }
        for (Person person : persons) {
            person.setNeedsReviewCount((int) faceRepository.findByPersonIdOrderByIdAsc(person.getId()).stream()
                    .filter(Face::isNeedsReview).count());
            personRepository.save(person);
        }
        personService.syncLibrary(libraryId);
        context.progress(100, done, pending.size());
        context.log("face cluster finished: pending=" + pending.size() + ", assigned=" + assigned
                + ", newPerson=" + created + ", threshold=" + threshold);
    }

    private double threshold(TaskContext context) {
        Object raw = context.payload().get("threshold");
        double value = raw instanceof Number number ? number.doubleValue() : DEFAULT_THRESHOLD;
        return Math.max(0.35, Math.min(0.55, value));
    }

    private void updateCentroid(Person person, float[] vector) {
        int count = Math.max(0, person.getFaceCount());
        float[] centroid = FloatVectorCodec.updateCentroid(person.getCentroid(), count, vector);
        person.setCentroid(FloatVectorCodec.encode(centroid));
        person.setFaceCount(count + 1);
        person.setModelVersion(person.getModelVersion());
    }

    /** 简化约束：CANNOT_LINK 记录在 pair 上；未分配 face 无源 person，暂不阻断。保留结构供拆分后使用。 */
    private Set<String> cannotLinkPairs(Long libraryId) {
        Set<String> pairs = new HashSet<>();
        feedbackRepository.findByLibraryIdAndKind(libraryId, "CANNOT_LINK").forEach(feedback ->
                pairs.add(pairKey(feedback.getPersonA(), feedback.getPersonB())));
        return pairs;
    }

    private boolean personAllows(Person person, Set<String> cannotLink) {
        return person.getId() != null && !cannotLink.contains(pairKey(person.getId(), person.getId()));
    }

    private static String pairKey(Long a, Long b) {
        long min = Math.min(a, b);
        long max = Math.max(a, b);
        return min + ":" + max;
    }

    private void resetUnnamed(Long libraryId) {
        for (Person person : personRepository.findByLibraryIdOrderByIdAsc(libraryId)) {
            if (person.getName() != null && !person.getName().isBlank()) {
                continue;
            }
            for (Face face : faceRepository.findByPersonIdOrderByIdAsc(person.getId())) {
                face.setPersonId(null);
                face.setNeedsReview(false);
                faceRepository.save(face);
            }
            personRepository.delete(person);
        }
        log.info("face cluster full reset: library={}", libraryId);
    }
}