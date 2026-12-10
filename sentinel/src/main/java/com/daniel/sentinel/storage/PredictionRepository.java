package com.daniel.sentinel.storage;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    List<Prediction> findByClearedAtIsNullAndOutcomeIsNull();

    List<Prediction> findByOutcomeIsNullOrderByMadeAt();
}
