package com.cloudalbum.system.repository;

import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.system.domain.TaskEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<TaskEntity, Long> {

    Optional<TaskEntity> findByIdempotencyKey(String idempotencyKey);

    Page<TaskEntity> findAllByOrderByIdDesc(Pageable pageable);

    Page<TaskEntity> findByStatusOrderByIdDesc(TaskStatus status, Pageable pageable);

    Page<TaskEntity> findByTypeOrderByIdDesc(TaskType type, Pageable pageable);

    Page<TaskEntity> findByStatusAndTypeOrderByIdDesc(TaskStatus status, TaskType type, Pageable pageable);

    List<TaskEntity> findByStatusInOrderByIdAsc(List<TaskStatus> statuses);

    List<TaskEntity> findByLibraryIdAndTypeAndStatusIn(Long libraryId, TaskType type, List<TaskStatus> statuses);

    long countByStatus(TaskStatus status);
}