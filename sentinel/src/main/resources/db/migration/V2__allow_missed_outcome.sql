ALTER TABLE predictions DROP CONSTRAINT predictions_outcome_check;

ALTER TABLE predictions
    ADD CONSTRAINT predictions_outcome_check
        CHECK (outcome IN ('CORRECT', 'INACCURATE', 'FALSE_ALARM', 'MISSED'));
