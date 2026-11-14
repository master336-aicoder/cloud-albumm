package com.cloudalbum.storage.repository;

import com.cloudalbum.storage.domain.StorageBackend;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StorageBackendRepository extends JpaRepository<StorageBackend, Long> {

    List<StorageBackend> findAllByOrderByIdAsc();

    List<StorageBackend> findByProtocolOrderByIdAsc(String protocol);

    boolean existsByName(String name);
}