package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.SetupRequest;
import com.cloudalbum.acc.api.SetupResponse;
import com.cloudalbum.acc.api.SetupStatusResponse;
import com.cloudalbum.acc.api.UserDto;
import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.FamilyGroup;
import com.cloudalbum.acc.domain.Membership;
import com.cloudalbum.acc.domain.Role;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.acc.repository.FamilyGroupRepository;
import com.cloudalbum.acc.repository.MembershipRepository;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.JwtService;
import com.cloudalbum.common.security.SessionService;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.LibraryBackend;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.storage.domain.BackendStatus;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class SetupService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{3,64}$");

    private final AppUserRepository userRepository;
    private final FamilyGroupRepository groupRepository;
    private final MembershipRepository membershipRepository;
    private final StorageBackendRepository storageBackendRepository;
    private final LibraryRepository libraryRepository;
    private final LibraryBackendRepository libraryBackendRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final JwtService jwtService;
    private final SessionService sessionService;
    private final ApplicationEventPublisher events;
    private final AppProperties props;

    public SetupStatusResponse status() {
        long count = userRepository.count();
        return new SetupStatusResponse(count > 0, props.getInstanceName(), count);
    }

    @Transactional
    public SetupResult initialize(SetupRequest request, String ip, String userAgent) {
        if (userRepository.count() > 0) {
            throw new BizException(ErrorCode.ACC_011);
        }
        if (!USERNAME_PATTERN.matcher(request.username()).matches()) {
            throw new BizException(ErrorCode.COM_002, "用户名需 3–64 位，仅允许字母、数字与 _.-");
        }
        AuthService.assertPasswordStrength(request.password());

        AppUser owner = new AppUser();
        owner.setUsername(request.username());
        owner.setPasswordHash(passwordEncoder.encode(request.password()));
        owner.setDisplayName(request.displayName() == null || request.displayName().isBlank()
                ? request.username() : request.displayName().trim());
        owner.setRole(Role.OWNER);
        owner = userRepository.save(owner);

        FamilyGroup group = new FamilyGroup();
        group.setName("我的家庭");
        group.setOwnerId(owner.getId());
        group = groupRepository.save(group);

        Membership membership = new Membership();
        membership.setGroupId(group.getId());
        membership.setUserId(owner.getId());
        membership.setRole("OWNER");
        membershipRepository.save(membership);

        StorageBackend backend = new StorageBackend();
        backend.setName("本地演示图库");
        backend.setProtocol("local");
        backend.setRootPath("./data/sample-photos");
        backend.setReadOnly(false);
        backend.setStatus(BackendStatus.UNKNOWN);
        backend.setConfigJson("{}");
        backend = storageBackendRepository.save(backend);

        Library library = new Library();
        library.setName(request.libraryName() == null || request.libraryName().isBlank()
                ? "我的相册" : request.libraryName().trim());
        library.setOwnerId(owner.getId());
        library.setGroupId(group.getId());
        library = libraryRepository.save(library);

        LibraryBackend mount = new LibraryBackend();
        mount.setLibraryId(library.getId());
        mount.setBackendId(backend.getId());
        membershipRepository.flush();
        libraryBackendRepository.save(mount);

        String sessionId = sessionService.register(owner.getId(), ip, userAgent);
        JwtService.TokenPair tokens = jwtService.issueTokens(owner.getId(), owner.getUsername(),
                owner.getDisplayName(), owner.getRole().name(), sessionId);
        events.publishEvent(new AuditEvent(owner.getId(), "INSTANCE_SETUP", "USER", owner.getId(),
                Map.of("instanceName", props.getInstanceName()), ip));
        return new SetupResult(tokens, authService.toDto(owner));
    }

    public record SetupResult(JwtService.TokenPair tokens, UserDto user) {
    }
}