package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.SavedSearch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SavedSearchRepository extends JpaRepository<SavedSearch, Long> {

    List<SavedSearch> findByUserIdOrderByIdAsc(Long userId);

    Optional<SavedSearch> findByUserIdAndName(Long userId, String name);
}