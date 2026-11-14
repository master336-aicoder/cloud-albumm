package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.Tag;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TagRepository extends JpaRepository<Tag, Long> {

    List<Tag> findByLibraryIdOrderByNameAsc(Long libraryId);

    List<Tag> findByLibraryIdAndParentId(Long libraryId, Long parentId);

    List<Tag> findByLibraryIdAndNameIgnoreCase(Long libraryId, String name);

    List<Tag> findByParentId(Long parentId);
}