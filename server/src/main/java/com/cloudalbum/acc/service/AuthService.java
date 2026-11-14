package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.LoginResponse;
import com.cloudalbum.acc.api.UpdateProfileRequest;
import com.cloudalbum.acc.api.UserDto;
import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.Permission;
import com.cloudalbum.acc.domain.UserStatus;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.common.security.JwtService;
import com.cloudalbum.common.security.SessionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Pattern PASSWORD_PATTERN = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{10,128}$");

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final SessionService sessionService;
    private final ApplicationEventPublisher events;
    private final AppProperties props;

    @Transactional
    public LoginResult login(String username, String password, String ip, String userAgent) {
        AppUser user = userRepository.findByUsername(username)
                .orElseThrow(() -> new BizException(ErrorCode.ACC_001));

        if (user.getStatus() == UserStatus.DISABLED) {
            throw new BizException(ErrorCode.ACC_005);
        }
        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long retryAfter = Duration.between(now, user.getLockedUntil()).toSeconds();
            throw new BizException(ErrorCode.ACC_004,
                    "账号已锁定，请 " + Math.max(1, retryAfter / 60) + " 分钟后重试",
                    Map.of("lockedUntil", user.getLockedUntil().toString()), Math.max(1, retryAfter));
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            int failed = user.getFailedAttempts() + 1;
            user.setFailedAttempts(failed);
            if (failed >= props.getSecurity().getLoginMaxFail()) {
                user.setLockedUntil(now.plus(Duration.ofMinutes(props.getSecurity().getLockMinutes())));
                userRepository.save(user);
                throw new BizException(ErrorCode.ACC_004, "连续登录失败，账号已锁定",
                        Map.of("lockedUntil", user.getLockedUntil().toString()),
                        (long) props.getSecurity().getLockMinutes() * 60);
            }
            userRepository.save(user);
            throw new BizException(ErrorCode.ACC_002, "用户名或密码错误，还可尝试 "
                    + (props.getSecurity().getLoginMaxFail() - failed) + " 次");
        }

        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        userRepository.save(user);

        String sessionId = sessionService.register(user.getId(), ip, userAgent);
        JwtService.TokenPair tokens = jwtService.issueTokens(
                user.getId(), user.getUsername(), user.getDisplayName(), user.getRole().name(), sessionId);
        events.publishEvent(new AuditEvent(user.getId(), "LOGIN", "USER", user.getId(),
                Map.of("username", user.getUsername()), ip));
        return new LoginResult(tokens, user);
    }

    public LoginResult refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BizException(ErrorCode.ACC_010);
        }
        JwtService.JwtClaims claims = jwtService.parse(refreshToken);
        if (!JwtService.TYPE_REFRESH.equals(claims.type())) {
            throw new BizException(ErrorCode.ACC_010);
        }
        if (sessionService.isRevoked(claims.sessionId())) {
            throw new BizException(ErrorCode.ACC_010);
        }
        AppUser user = userRepository.findById(claims.userId())
                .orElseThrow(() -> new BizException(ErrorCode.ACC_010));
        if (!user.isActive()) {
            throw new BizException(ErrorCode.ACC_005);
        }
        sessionService.touch(claims.sessionId());
        JwtService.TokenPair tokens = jwtService.issueTokens(
                user.getId(), user.getUsername(), user.getDisplayName(), user.getRole().name(), claims.sessionId());
        return new LoginResult(tokens, user);
    }

    public LoginResponse toResponse(LoginResult result) {
        return new LoginResponse(result.tokens().accessToken(), result.tokens().expiresIn(),
                toDto(result.user()));
    }

    public UserDto toDto(AppUser user) {
        List<String> permissions = Permission.of(user.getRole()).stream().map(Enum::name).sorted().toList();
        return new UserDto(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(),
                user.getRole().name(), permissions, user.getTimezone());
    }

    public UserDto me(Long userId) {
        return toDto(get(userId));
    }

    @Transactional
    public UserDto updateProfile(Long userId, UpdateProfileRequest request) {
        AppUser user = get(userId);
        if (request.displayName() != null && !request.displayName().isBlank()) {
            user.setDisplayName(request.displayName().trim());
        }
        if (request.timezone() != null && !request.timezone().isBlank()) {
            try {
                ZoneId.of(request.timezone());
            } catch (Exception e) {
                throw new BizException(ErrorCode.COM_002, "时区非法",
                        Map.of("field", "timezone", "reason", "invalid zone id"));
            }
            user.setTimezone(request.timezone());
        }
        if (request.newPassword() != null && !request.newPassword().isBlank()) {
            if (request.oldPassword() == null || !passwordEncoder.matches(request.oldPassword(), user.getPasswordHash())) {
                throw new BizException(ErrorCode.ACC_002, "旧口令不正确");
            }
            if (!PASSWORD_PATTERN.matcher(request.newPassword()).matches()) {
                throw new BizException(ErrorCode.ACC_007);
            }
            user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        }
        userRepository.save(user);
        events.publishEvent(AuditEvent.of(userId, "PROFILE_UPDATE", "USER", userId));
        return toDto(user);
    }

    public void logout(CurrentUser user) {
        if (user == null) {
            return;
        }
        sessionService.revoke(user.sessionId());
        events.publishEvent(AuditEvent.of(user.id(), "LOGOUT", "USER", user.id()));
    }

    public long refreshTtlSeconds() {
        return jwtService.refreshTtlSeconds();
    }

    public AppUser get(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.COM_003));
    }

    public static void assertPasswordStrength(String password) {
        if (password == null || !PASSWORD_PATTERN.matcher(password).matches()) {
            throw new BizException(ErrorCode.ACC_007);
        }
    }

    public record LoginResult(JwtService.TokenPair tokens, AppUser user) {
    }
}