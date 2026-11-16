package com.cloudalbum.organize.service;

import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.repository.FaceRepository;
import com.cloudalbum.organize.repository.PersonAssetRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动自检：人脸聚类早期版本只写 face.person_id，未维护 person_asset，
 * 导致人物卡片有照片数、点进详情却为空。检测到“有人脸但无关联”时按库重建一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PersonAssetReconciler {

    private final PersonRepository personRepository;
    private final FaceRepository faceRepository;
    private final PersonAssetRepository personAssetRepository;
    private final PersonService personService;

    @EventListener(ApplicationReadyEvent.class)
    public void reconcile() {
        List<Person> people = personRepository.findAll();
        if (people.isEmpty()) {
            return;
        }
        List<Long> staleLibraries = people.stream()
                .filter(person -> faceRepository.countByPersonId(person.getId()) > 0)
                .filter(person -> personAssetRepository.countByPersonId(person.getId()) == 0)
                .map(Person::getLibraryId)
                .distinct()
                .toList();
        for (Long libraryId : staleLibraries) {
            try {
                personService.syncLibrary(libraryId);
                log.info("person assets rebuilt from faces: library={}", libraryId);
            } catch (Exception e) {
                log.warn("person assets rebuild failed: library={} reason={}", libraryId, e.getMessage());
            }
        }
    }
}