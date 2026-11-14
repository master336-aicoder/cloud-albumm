package com.cloudalbum.acc.repository;

import com.cloudalbum.acc.domain.ClientDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ClientDeviceRepository extends JpaRepository<ClientDevice, Long> {

    Optional<ClientDevice> findByDeviceKey(String deviceKey);

    Optional<ClientDevice> findBySessionId(String sessionId);

    List<ClientDevice> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<ClientDevice> findAllByOrderByCreatedAtDesc();
}