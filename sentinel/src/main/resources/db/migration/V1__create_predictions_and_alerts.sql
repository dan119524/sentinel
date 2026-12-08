CREATE TABLE predictions (
    id                   BIGSERIAL PRIMARY KEY,
    made_at              TIMESTAMPTZ      NOT NULL,
    predicted_failure_at TIMESTAMPTZ      NOT NULL,
    low_point            DOUBLE PRECISION NOT NULL,
    slope_per_minute     DOUBLE PRECISION NOT NULL,
    cleared_at           TIMESTAMPTZ,
    outcome              VARCHAR(20) CHECK (outcome IN ('CORRECT', 'INACCURATE', 'FALSE_ALARM')),
    actual_failure_at    TIMESTAMPTZ
);

CREATE TABLE alerts (
    id            BIGSERIAL PRIMARY KEY,
    prediction_id BIGINT      NOT NULL REFERENCES predictions (id),
    sent_at       TIMESTAMPTZ NOT NULL
);
