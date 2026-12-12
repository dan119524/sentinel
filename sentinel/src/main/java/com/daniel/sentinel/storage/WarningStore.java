package com.daniel.sentinel.storage;

import com.daniel.sentinel.diagnosis.Problem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class WarningStore {

    private final PredictionRepository predictions;
    private final AlertRepository alerts;

    public WarningStore(PredictionRepository predictions, AlertRepository alerts) {
        this.predictions = predictions;
        this.alerts = alerts;
    }

    @Transactional(readOnly = true)
    public boolean hasActiveWarning() {
        return !predictions.findByClearedAtIsNullAndOutcomeIsNull().isEmpty();
    }

    @Transactional
    public Prediction warningStarted(Instant now, double minutesLeft, double lowPoint, double slopePerMinute,
                                     Problem problem) {
        Instant predictedFailureAt = now.plus(Duration.ofMillis(Math.round(minutesLeft * 60_000)));
        Prediction prediction = predictions.save(new Prediction(now, predictedFailureAt, lowPoint, slopePerMinute, problem));
        alerts.save(new Alert(prediction, now));
        return prediction;
    }

    @Transactional
    public void warningCleared(Instant now) {
        predictions.findByClearedAtIsNullAndOutcomeIsNull().forEach(prediction -> prediction.clear(now));
    }

    @Transactional(readOnly = true)
    public List<Prediction> unscored() {
        return predictions.findByOutcomeIsNullOrderByMadeAt();
    }

    @Transactional
    public void score(Long predictionId, Outcome outcome, Instant actualFailureAt) {
        predictions.findById(predictionId).ifPresent(prediction -> prediction.score(outcome, actualFailureAt));
    }
}
