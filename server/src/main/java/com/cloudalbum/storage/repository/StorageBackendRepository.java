package com.cloudalbum.storage.repository;

import com.cloudalbum.storage.domain.StorageBackend;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface StorageBackendRepository extends JpaRepository<StorageBackend, Long> {

    List<StorageBackend> findAllByOrderByIdAsc();

    List<StorageBackend> findByProtocolOrderByIdAsc(String protocol);

    boolean existsByName(String name);

    /** 只读分组计数：不加载 configJson、不触发连接。 */
    @Query("select b.status, count(b) from StorageBackend b group by b.status")
    List<Object[]> countGroupByStatus();
}