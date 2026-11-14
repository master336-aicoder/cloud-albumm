package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.Person;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PersonRepository extends JpaRepository<Person, Long> {

    List<Person> findByLibraryIdOrderByIdAsc(Long libraryId);

    List<Person> findByLibraryIdAndNameIgnoreCase(Long libraryId, String name);
}