package com.daniel.sentinel.storage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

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
    public Prediction warningStarted(Instant now, double minutesLeft, double lowPoint, double slopePerMinute) {
        Instant predictedFailureAt = now.plus(Duration.ofMillis(Math.round(minutesLeft * 60_000)));
        Prediction prediction = predictions.save(new Prediction(now, predictedFailureAt, lowPoint, slopePerMinute));
        alerts.save(new Alert(prediction, now));
        return prediction;
    }

    @Transactional
    public void warningCleared(Instant now) {
        predictions.findByClearedAtIsNullAndOutcomeIsNull().forEach(prediction -> prediction.clear(now));
    }
}
