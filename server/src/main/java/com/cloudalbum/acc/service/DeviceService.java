package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.DeviceDtos;
import com.cloudalbum.acc.api.UserDto;
import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.ClientDevice;
import com.cloudalbum.acc.domain.DevicePairing;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.acc.repository.ClientDeviceRepository;
import com.cloudalbum.acc.repository.DevicePairingRepository;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.JwtService;
import com.cloudalbum.common.security.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 设备配对：配对码明文只返回一次，库中保存 SHA-256 摘要；设备 refresh 与 session 绑定。
 */
@Service
@RequiredArgsConstructor
public class DeviceService {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TTL = Duration.ofMinutes(10);

    private final DevicePairingRepository pairingRepository;
    private final ClientDeviceRepository deviceRepository;
    private final AppUserRepository userRepository;
    private final SessionService sessionService;
    private final JwtService jwtService;
    private final AuthService authService;
    private final ApplicationEventPublisher events;

    @Transactional
    public DeviceDtos.PairingCodeResponse createPairing(Long userId, DeviceDtos.CreatePairingRequest request) {
        String code = nextCode();
        DevicePairing pairing = new DevicePairing();
        pairing.setCodeHash(sha256(code));
        pairing.setCreatedBy(userId);
        pairing.setDeviceName(request == null ? null : request.deviceName());
        pairing.setExpiresAt(Instant.now().plus(TTL));
        pairingRepository.save(pairing);
        events.publishEvent(AuditEvent.of(userId, "DEVICE_PAIRING_CREATE", "DEVICE", pairing.getId()));
        return new DeviceDtos.PairingCodeResponse(code, pairing.getExpiresAt(), TTL.toSeconds());
    }

    @Transactional
    public DeviceDtos.PairResponse pair(DeviceDtos.PairRequest request, String ip, String userAgent) {
        DevicePairing pairing = pairingRepository.findByCodeHash(sha256(request.code().trim().toUpperCase(Locale.ROOT)))
                .orElseThrow(() -> new BizException(ErrorCode.ACC_003, "配对码无效或已使用"));
        if (!pairing.isUsable(Instant.now())) {
            throw new BizException(ErrorCode.ACC_003, "配对码无效或已使用");
        }
        AppUser user = userRepository.findById(pairing.getCreatedBy())
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "用户不存在"));
        if (!user.isActive()) {
            throw new BizException(ErrorCode.ACC_005);
        }
        String deviceKey = UUID.randomUUID().toString().replace("-", "");
        String sid = sessionService.register(user.getId(), ip,
                (userAgent == null ? "client" : userAgent) + " device=" + deviceKey);
        ClientDevice device = new ClientDevice();
        device.setDeviceKey(deviceKey);
        device.setUserId(user.getId());
        device.setName(request.deviceName() == null || request.deviceName().isBlank()
                ? "未命名设备" : request.deviceName().trim());
        device.setPlatform(request.platform() == null || request.platform().isBlank()
                ? "unknown" : request.platform().trim());
        device.setClientVersion(request.version());
        device.setSessionId(sid);
        device.setLastIp(ip);
        device.setLastSeenAt(Instant.now());
        device = deviceRepository.save(device);
        pairing.consume(device.getId());
        pairingRepository.save(pairing);

        JwtService.TokenPair tokens = jwtService.issueTokens(user.getId(), user.getUsername(),
                user.getDisplayName(), user.getRole().name(), sid);
        UserDto userDto = authService.toDto(user);
        events.publishEvent(AuditEvent.of(user.getId(), "DEVICE_PAIR", "DEVICE", device.getId()));
        return new DeviceDtos.PairResponse(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(),
                deviceKey, userDto);
    }

    /** 客户端 refresh：设备被撤销后立即失效。 */
    public DeviceDtos.PairResponse refresh(String refreshToken, String ip) {
        JwtService.JwtClaims claims = jwtService.parse(refreshToken);
        if (!JwtService.TYPE_REFRESH.equals(claims.type())) {
            throw new BizException(ErrorCode.ACC_010);
        }
        ClientDevice device = deviceRepository.findBySessionId(claims.sessionId())
                .orElseThrow(() -> new BizException(ErrorCode.ACC_010));
        if (device.isRevoked() || sessionService.isRevoked(claims.sessionId())) {
            throw new BizException(ErrorCode.ACC_010);
        }
        AuthService.LoginResult result = authService.refresh(refreshToken);
        device.touch(ip);
        deviceRepository.save(device);
        return new DeviceDtos.PairResponse(result.tokens().accessToken(), result.tokens().refreshToken(),
                result.tokens().expiresIn(), device.getDeviceKey(), authService.toDto(result.user()));
    }

    public List<DeviceDtos.DeviceDto> list(Long userId) {
        return deviceRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(this::toDto).toList();
    }

    public List<DeviceDtos.DeviceDto> listAll() {
        return deviceRepository.findAllByOrderByCreatedAtDesc().stream().map(this::toDto).toList();
    }

    @Transactional
    public void revoke(Long id, Long userId, boolean admin) {
        ClientDevice device = deviceRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "设备不存在"));
        if (!admin && !device.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.COM_004);
        }
        device.revoke();
        deviceRepository.save(device);
        sessionService.revoke(device.getSessionId());
        events.publishEvent(AuditEvent.of(userId, "DEVICE_REVOKE", "DEVICE", id));
    }

    public DeviceDtos.CapabilitiesResponse capabilities() {
        return new DeviceDtos.CapabilitiesResponse("1.0", "1.0.0", 64 * 1024 * 1024,
                List.of("CHUNKED_UPLOAD", "INSTANT_UPLOAD", "SYNC_PUSH", "SSE", "SHARE_GUEST",
                        "TREE_NAV", "BACKUP", "DEVICE_PAIRING"),
                Instant.now());
    }

    private DeviceDtos.DeviceDto toDto(ClientDevice device) {
        String display = userRepository.findById(device.getUserId())
                .map(AppUser::getDisplayName).orElse(null);
        return new DeviceDtos.DeviceDto(device.getId(), device.getDeviceKey(), device.getName(),
                device.getPlatform(), device.getClientVersion(), device.getCreatedAt(),
                device.getLastSeenAt(), device.isRevoked(), display);
    }

    private String nextCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            if (pairingRepository.findByCodeHash(sha256(code.toString())).isEmpty()) {
                return code.toString();
            }
        }
        throw new BizException(ErrorCode.COM_009, "配对码生成失败");
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}