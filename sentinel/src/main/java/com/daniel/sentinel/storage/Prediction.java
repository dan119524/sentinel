package com.daniel.sentinel.storage;

import com.daniel.sentinel.diagnosis.Problem;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "predictions")
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Instant madeAt;
    private Instant predictedFailureAt;
    private double lowPoint;
    private double slopePerMinute;
    private Instant clearedAt;

    @Enumerated(EnumType.STRING)
    private Outcome outcome;

    private Instant actualFailureAt;

    @Enumerated(EnumType.STRING)
    private Problem problem;

    protected Prediction() {
    }

    public Prediction(Instant madeAt, Instant predictedFailureAt, double lowPoint, double slopePerMinute,
                      Problem problem) {
        this.madeAt = madeAt;
        this.predictedFailureAt = predictedFailureAt;
        this.lowPoint = lowPoint;
        this.slopePerMinute = slopePerMinute;
        this.problem = problem;
    }

    public void clear(Instant at) {
        this.clearedAt = at;
    }

    public void score(Outcome outcome, Instant actualFailureAt) {
        this.outcome = outcome;
        this.actualFailureAt = actualFailureAt;
    }

    public boolean isActive() {
        return clearedAt == null && outcome == null;
    }

    public Long getId() {
        return id;
    }

    public Instant getMadeAt() {
        return madeAt;
    }

    public Instant getPredictedFailureAt() {
        return predictedFailureAt;
    }

    public double getLowPoint() {
        return lowPoint;
    }

    public double getSlopePerMinute() {
        return slopePerMinute;
    }

    public Instant getClearedAt() {
        return clearedAt;
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public Instant getActualFailureAt() {
        return actualFailureAt;
    }

    public Problem getProblem() {
        return problem;
    }
}
