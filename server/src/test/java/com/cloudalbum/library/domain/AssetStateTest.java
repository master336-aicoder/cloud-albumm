package com.cloudalbum.library.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AssetStateTest {

    @Test
    void missingTwiceBecomesDeleted() {
        Asset asset = new Asset();
        asset.setStatus(AssetStatus.ACTIVE);

        asset.markMissing();
        assertThat(asset.getStatus()).isEqualTo(AssetStatus.MISSING);
        assertThat(asset.confirmDeleted()).isFalse();

        asset.markMissing();
        assertThat(asset.confirmDeleted()).isTrue();
        assertThat(asset.getStatus()).isEqualTo(AssetStatus.DELETED);
        assertThat(asset.getDeletedAt()).isNotNull();
    }

    @Test
    void deletedStaysDeleted() {
        Asset asset = new Asset();
        asset.setStatus(AssetStatus.DELETED);
        asset.markMissing();
        assertThat(asset.getStatus()).isEqualTo(AssetStatus.DELETED);
        assertThat(asset.confirmDeleted()).isFalse();
    }
}