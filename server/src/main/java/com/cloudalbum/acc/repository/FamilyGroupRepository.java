package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.FamilyGroup;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FamilyGroupRepository extends JpaRepository<FamilyGroup, Long> {

    List<FamilyGroup> findAllByOrderByIdAsc();
}