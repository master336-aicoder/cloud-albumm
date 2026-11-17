package com.cloudalbum.ai.face.install;

import com.cloudalbum.common.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 安装来源白名单：URL/锚点只来自服务端配置；缺锚点或形态非法则整体禁用。 */
@Slf4j
@Component
public class FaceModelSourceCatalog {

    public record Endpoint(String url, String sha256, String member, String memberSha256, long expectedBytes) {
        public boolean configured() {
            return url != null && !url.isBlank() && sha256 != null && !sha256.isBlank();
        }
    }

    public record SourceSpec(String id, Endpoint detect, Endpoint embed) {
        public boolean configured() {
            return detect.configured() && embed.configured()
                    && embed.member() != null && !embed.member().isBlank()
                    && embed.memberSha256() != null && !embed.memberSha256().isBlank();
        }
    }

    private final Map<String, SourceSpec> sources = new LinkedHashMap<>();
    private final boolean enabled;

    public FaceModelSourceCatalog(AppProperties props) {
        AppProperties.Install install = props.getAi().getFace().getInstall();
        boolean ok = install.isEnabled();
        if (ok) {
            for (Map.Entry<String, AppProperties.Source> entry : install.getSources().entrySet()) {
                SourceSpec spec = toSpec(entry.getKey(), entry.getValue());
                if (!spec.configured() || !validEndpoints(spec, install.isAllowHttpLoopback())) {
                    ok = false;
                } else {
                    sources.put(spec.id(), spec);
                }
            }
            if (sources.isEmpty()) {
                ok = false;
            }
        }
        this.enabled = ok;
        if (!this.enabled) {
            log.warn("face install disabled: source-not-ready");
        }
        if (install.getMaxConcurrent() > 1) {
            log.warn("face install max-concurrent>1 unsupported; fallback to 1");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public SourceSpec source(String sourceId) {
        return sources.get(sourceId);
    }

    public List<SourceSpec> sources() {
        return new ArrayList<>(sources.values());
    }

    private static SourceSpec toSpec(String id, AppProperties.Source source) {
        return new SourceSpec(id, toEndpoint(source.getDetect()), toEndpoint(source.getEmbed()));
    }

    private static Endpoint toEndpoint(AppProperties.Endpoint endpoint) {
        return new Endpoint(endpoint.getUrl(), endpoint.getSha256(), endpoint.getMember(),
                endpoint.getMemberSha256(), endpoint.getExpectedBytes());
    }

    private static boolean validEndpoints(SourceSpec spec, boolean allowHttpLoopback) {
        return validEndpoint(spec.detect(), allowHttpLoopback) && validEndpoint(spec.embed(), allowHttpLoopback);
    }

    private static boolean validEndpoint(Endpoint endpoint, boolean allowHttpLoopback) {
        try {
            URI uri = URI.create(endpoint.url());
            if (uri.getQuery() != null || uri.getFragment() != null) {
                return false;
            }
            String scheme = uri.getScheme();
            if ("https".equalsIgnoreCase(scheme)) {
                return true;
            }
            if (allowHttpLoopback && "http".equalsIgnoreCase(scheme)) {
                return "127.0.0.1".equals(uri.getHost()) || "localhost".equalsIgnoreCase(uri.getHost());
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}