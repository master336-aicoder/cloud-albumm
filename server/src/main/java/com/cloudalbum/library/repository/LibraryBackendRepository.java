package com.cloudalbum.library.repository;

import com.cloudalbum.library.domain.LibraryBackend;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LibraryBackendRepository extends JpaRepository<LibraryBackend, Long> {

    List<LibraryBackend> findByLibraryIdAndEnabledTrue(Long libraryId);

    List<LibraryBackend> findByLibraryId(Long libraryId);

    boolean existsByLibraryIdAndBackendId(Long libraryId, Long backendId);

    Optional<LibraryBackend> findByLibraryIdAndBackendId(Long libraryId, Long backendId);

    void deleteByLibraryIdAndBackendId(Long libraryId, Long backendId);
}