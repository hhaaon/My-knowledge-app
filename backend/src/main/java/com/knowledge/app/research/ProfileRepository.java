package com.knowledge.app.research;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileRepository extends JpaRepository<PersonProfile, Long> {
    List<PersonProfile> findByStatus(ResearchStatus status);
}
