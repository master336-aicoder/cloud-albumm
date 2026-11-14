package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.Album;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlbumRepository extends JpaRepository<Album, Long> {

    List<Album> findByLibraryIdOrderByIdAsc(Long libraryId);

    List<Album> findByParentId(Long parentId);

    List<Album> findByLibraryIdAndNameIgnoreCase(Long libraryId, String name);
}