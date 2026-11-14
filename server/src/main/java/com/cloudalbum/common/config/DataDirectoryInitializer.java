package com.cloudalbum.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 启动时准备运行期目录（派生件/上传/备份/示例素材）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataDirectoryInitializer implements ApplicationRunner {

    private final AppProperties props;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        for (String dir : new String[]{props.getCacheDir(), props.getUploadDir(), props.getBackupDir(), "./data/sample-photos"}) {
            Path path = Path.of(dir).toAbsolutePath().normalize();
            Files.createDirectories(path);
            log.debug("data dir ready: {}", path);
        }
    }
}