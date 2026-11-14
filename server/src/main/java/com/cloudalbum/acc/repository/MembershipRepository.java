package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.Membership;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MembershipRepository extends JpaRepository<Membership, Long> {

    List<Membership> findByGroupIdOrderByIdAsc(Long groupId);

    List<Membership> findByUserId(Long userId);

    Optional<Membership> findByGroupIdAndUserId(Long groupId, Long userId);

    void deleteByGroupIdAndUserId(Long groupId, Long userId);
}