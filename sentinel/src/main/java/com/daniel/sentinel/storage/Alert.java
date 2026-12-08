package com.daniel.sentinel.storage;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "alerts")
public class Alert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prediction_id")
    private Prediction prediction;

    private Instant sentAt;

    protected Alert() {
    }

    public Alert(Prediction prediction, Instant sentAt) {
        this.prediction = prediction;
        this.sentAt = sentAt;
    }

    public Long getId() {
        return id;
    }

    public Prediction getPrediction() {
        return prediction;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
