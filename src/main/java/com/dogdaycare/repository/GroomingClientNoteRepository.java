package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingClientNote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroomingClientNoteRepository
        extends JpaRepository<GroomingClientNote, Long> {

    List<GroomingClientNote>
    findByGroomingClientIdOrderByCreatedAtDesc(
            Long groomingClientId
    );
}