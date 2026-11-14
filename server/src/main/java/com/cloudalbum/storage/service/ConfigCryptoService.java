package com.cloudalbum.storage.service;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 存储配置加密：AES-256-GCM，密文格式 v1:{iv}:{cipher}；兼容历史明文。
 */
@Slf4j
@Component
public class ConfigCryptoService {

    private static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public ConfigCryptoService(AppProperties props) {
        byte[] raw;
        String configured = props.getSecretKey();
        if (configured == null || configured.isBlank()) {
            raw = new byte[32];
            random.nextBytes(raw);
            log.warn("APP_SECRET_KEY 未配置，存储配置使用临时密钥（重启后需重新录入连接配置）");
        } else {
            try {
                raw = Base64.getDecoder().decode(configured);
            } catch (IllegalArgumentException e) {
                raw = configured.getBytes(StandardCharsets.UTF_8);
            }
            if (raw.length < 32) {
                try {
                    raw = MessageDigest.getInstance("SHA-256").digest(raw);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public String encrypt(String plaintext) {
        if (plaintext == null) {
            return "{}";
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new BizException(ErrorCode.COM_999, "配置加密失败");
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.isBlank()) {
            return "{}";
        }
        if (!stored.startsWith(PREFIX)) {
            return stored;
        }
        try {
            String[] parts = stored.split(":", 3);
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            byte[] encrypted = Base64.getDecoder().decode(parts[2]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new BizException(ErrorCode.COM_999, "配置解密失败");
        }
    }
}