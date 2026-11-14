package com.cloudalbum.common.config;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.resource.ResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * SPA 路由回退：非 /api、/actuator 的路径若无静态资源则回退 index.html。
 * 访客分享页 /s/:token 属于前端路由，API 位于 /api/v1/s/**，因此不再排除 /s。
 */
@Component
public class SpaResourceResolver implements ResourceResolver {

    private final Resource index = new ClassPathResource("static/index.html");

    @Override
    public Resource resolveResource(HttpServletRequest request, String requestPath,
                                    List<? extends Resource> locations, ResourceResolverChain chain) {
        if (requestPath.startsWith("api/") || requestPath.startsWith("actuator/")
                || requestPath.startsWith("v3/")) {
            return null;
        }
        Resource resource = chain.resolveResource(request, requestPath, locations);
        if (resource != null) {
            return resource;
        }
        if (index.exists() && !requestPath.contains(".")) {
            return index;
        }
        return null;
    }

    @Override
    public String resolveUrlPath(String resourcePath, List<? extends Resource> locations,
                                 ResourceResolverChain chain) {
        return chain.resolveUrlPath(resourcePath, locations);
    }
}