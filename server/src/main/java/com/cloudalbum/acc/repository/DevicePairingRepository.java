package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.DevicePairing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DevicePairingRepository extends JpaRepository<DevicePairing, Long> {

    Optional<DevicePairing> findByCodeHash(String codeHash);
}