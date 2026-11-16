package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.Face;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FaceRepository extends JpaRepository<Face, Long> {

    List<Face> findByAssetIdOrderByIdAsc(Long assetId);

    List<Face> findByLibraryIdAndPersonIdIsNullOrderByIdAsc(Long libraryId);

    List<Face> findByLibraryIdOrderByIdAsc(Long libraryId);

    List<Face> findByPersonIdOrderByIdAsc(Long personId);

    long countByPersonId(Long personId);

    long countByLibraryId(Long libraryId);

    void deleteByPersonId(Long personId);
}