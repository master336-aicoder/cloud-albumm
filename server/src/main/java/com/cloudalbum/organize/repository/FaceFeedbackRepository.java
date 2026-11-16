package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.FaceFeedback;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FaceFeedbackRepository extends JpaRepository<FaceFeedback, Long> {

    List<FaceFeedback> findByLibraryId(Long libraryId);

    List<FaceFeedback> findByLibraryIdAndKind(Long libraryId, String kind);
}