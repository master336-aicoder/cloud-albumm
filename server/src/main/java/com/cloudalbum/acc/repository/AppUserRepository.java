package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);

    boolean existsByUsername(String username);

    long countByRole(String role);

    List<AppUser> findByRoleOrderByIdAsc(Role role);
}