ALTER TABLE predictions
    ADD COLUMN problem VARCHAR(20) CHECK (problem IN ('LEAK', 'SLOW_QUERIES', 'UNKNOWN'));
