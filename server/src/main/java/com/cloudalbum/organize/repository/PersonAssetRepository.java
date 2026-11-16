package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.PersonAsset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface PersonAssetRepository extends JpaRepository<PersonAsset, Long> {

    List<PersonAsset> findByPersonId(Long personId);

    long countByPersonId(Long personId);

    void deleteByPersonId(Long personId);

    void deleteByPersonIdIn(Collection<Long> personIds);
}