package com.cloudalbum.tree.api;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

public final class TreeDtos {

    private TreeDtos() {
    }

    public record Capabilities(boolean drag, boolean drop, boolean rename, boolean delete) {
    }

    public record TreeNode(String id, String parentId, String type, String label, boolean hasChildren,
                           Long count, List<String> badges, Capabilities capabilities) {
    }

    public record TreePage(List<TreeNode> items, String nextCursor) {
    }

    public record TreePathMatch(TreeNode node, List<TreeNode> path) {
    }

    public record TreeSearch(List<TreePathMatch> matches) {
    }

    public record MoveRequest(@NotBlank String sourceId, String targetId, String newName) {
    }

    public record MoveResponse(boolean ok, TreeNode node) {
    }

    public record MkdirRequest(@NotBlank String parentId, @NotBlank String name) {
    }

    public record DeleteRequest(@NotBlank String id) {
    }

    public record CopyRequest(@NotBlank String sourceId, @NotBlank String targetId, String newName) {
    }
}