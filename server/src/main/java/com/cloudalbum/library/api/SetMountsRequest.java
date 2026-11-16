package com.cloudalbum.library.api;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 整体设置媒体库挂载的存储库集合，服务端按差量挂载/卸载。 */
public record SetMountsRequest(@NotNull List<Long> backendIds) {
}