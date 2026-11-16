package com.cloudalbum.library.repository;

import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.ScanState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LibraryRepository extends JpaRepository<Library, Long> {

    List<Library> findAllByOrderByIdAsc();

    List<Library> findByOwnerIdOrderByIdAsc(Long ownerId);

    List<Library> findByScanState(ScanState scanState);
}