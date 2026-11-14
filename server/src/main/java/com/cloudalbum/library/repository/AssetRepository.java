package com.cloudalbum.library.repository;

import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    Optional<Asset> findByBackendIdAndStorageKey(Long backendId, String storageKey);

    Optional<Asset> findFirstByContentHashAndStatus(String contentHash, AssetStatus status);

    List<Asset> findByBackendIdAndStatus(Long backendId, AssetStatus status);

    List<Asset> findByLibraryIdAndStatus(Long libraryId, AssetStatus status);

    long countByLibraryIdAndStatus(Long libraryId, AssetStatus status);

    long countByStatus(AssetStatus status);

    @Query("""
            select a from Asset a
            where a.libraryId = :libraryId
              and a.status = :status
              and a.takenAt is not null
              and (:cursorTime is null
                   or a.takenAt < :cursorTime
                   or (a.takenAt = :cursorTime and a.id < :cursorId))
            order by a.takenAt desc, a.id desc
            """)
    List<Asset> findTimeline(@Param("libraryId") Long libraryId,
                             @Param("status") AssetStatus status,
                             @Param("cursorTime") Instant cursorTime,
                             @Param("cursorId") Long cursorId,
                             Pageable pageable);

    List<Asset> findByLibraryIdAndStatusAndTakenAtIsNullOrderByIdDesc(Long libraryId, AssetStatus status);

    @Query("select coalesce(sum(a.sizeBytes), 0) from Asset a where a.libraryId = :libraryId and a.status = :status")
    long sumSizeBytes(@Param("libraryId") Long libraryId, @Param("status") AssetStatus status);

    @Query("select coalesce(sum(a.sizeBytes), 0) from Asset a where a.status = :status")
    long sumAllSizeBytes(@Param("status") AssetStatus status);

    @Query("""
            select a from Asset a
            where a.status = :status
              and (:libraryId is null or a.libraryId = :libraryId)
              and (:q = ''
                   or lower(a.fileName) like lower(concat('%', :q, '%'))
                   or lower(coalesce(a.description, '')) like lower(concat('%', :q, '%'))
                   or lower(coalesce(a.cameraModel, '')) like lower(concat('%', :q, '%'))
                   or lower(coalesce(a.gpsCity, '')) like lower(concat('%', :q, '%')))
            order by a.takenAt desc, a.id desc
            """)
    Page<Asset> search(@Param("q") String q,
                       @Param("libraryId") Long libraryId,
                       @Param("status") AssetStatus status,
                       Pageable pageable);

    long countByLibraryIdAndStatusAndVideo(Long libraryId, AssetStatus status, boolean video);

    List<Asset> findByContentHashAndStatus(String contentHash, AssetStatus status);

    List<Asset> findByLibraryIdAndContentHashAndStatus(Long libraryId, String contentHash, AssetStatus status);

    List<Asset> findByBackendIdAndContentHashAndStatus(Long backendId, String contentHash, AssetStatus status);

    List<Asset> findByLibraryIdAndDuplicateOfIsNotNull(Long libraryId);

    List<Asset> findByStatusAndMissingIgnoredFalse(AssetStatus status);

    List<Asset> findByLibraryIdAndStatusAndMissingIgnoredFalse(Long libraryId, AssetStatus status);

    @Query("""
            select a from Asset a
            where a.status = :status
              and (:libraryId is null or a.libraryId = :libraryId)
            order by a.deletedAt desc, a.id desc
            """)
    Page<Asset> findTrash(@Param("libraryId") Long libraryId,
                          @Param("status") AssetStatus status,
                          Pageable pageable);

    @Query("""
            select a from Asset a
            where a.status = :status
              and a.missingIgnored = false
              and (:libraryId is null or a.libraryId = :libraryId)
            order by a.id desc
            """)
    Page<Asset> findMissing(@Param("libraryId") Long libraryId,
                            @Param("status") AssetStatus status,
                            Pageable pageable);

    @Query("select coalesce(sum(a.sizeBytes), 0) from Asset a where a.libraryId in :libraryIds and a.status = :status")
    long sumSizeBytesByLibraries(@Param("libraryIds") List<Long> libraryIds, @Param("status") AssetStatus status);
}