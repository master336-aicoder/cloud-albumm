package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.AclGrant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AclGrantRepository extends JpaRepository<AclGrant, Long> {

    List<AclGrant> findByResourceTypeAndResourceId(String resourceType, Long resourceId);

    List<AclGrant> findBySubjectTypeAndSubjectId(String subjectType, Long subjectId);

    boolean existsBySubjectTypeAndSubjectIdAndResourceTypeAndResourceIdAndPermission(
            String subjectType, Long subjectId, String resourceType, Long resourceId, String permission);
}