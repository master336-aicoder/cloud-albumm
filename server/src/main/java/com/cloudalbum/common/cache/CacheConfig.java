package com.cloudalbum.common.cache;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;

/**
 * 本地缓存基线（07 §8.3）。派生件文件不入缓存，直接落内容寻址目录。
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String TIMELINE = "timeline";
    public static final String ASSET = "asset";
    public static final String PERMISSION = "perm";
    public static final String STORAGE_CAPABILITY = "cap";
    public static final String SHARE = "share";

    @Bean
    public CacheManager cacheManager() {
        SimpleCacheManager manager = new SimpleCacheManager();
        manager.setCaches(List.of(
                new CaffeineCache(TIMELINE, Caffeine.newBuilder()
                        .maximumSize(200).expireAfterWrite(Duration.ofSeconds(60)).build()),
                new CaffeineCache(ASSET, Caffeine.newBuilder()
                        .maximumSize(5_000).expireAfterWrite(Duration.ofMinutes(10)).build()),
                new CaffeineCache(PERMISSION, Caffeine.newBuilder()
                        .maximumSize(100).expireAfterWrite(Duration.ofMinutes(5)).build()),
                new CaffeineCache(STORAGE_CAPABILITY, Caffeine.newBuilder()
                        .maximumSize(50).expireAfterWrite(Duration.ofMinutes(30)).build()),
                new CaffeineCache(SHARE, Caffeine.newBuilder()
                        .maximumSize(2_000).expireAfterWrite(Duration.ofMinutes(5)).build())
        ));
        return manager;
    }
}