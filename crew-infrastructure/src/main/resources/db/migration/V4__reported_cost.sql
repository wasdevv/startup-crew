ALTER TABLE llm_calls
    ADD COLUMN reported_cost_micros bigint CHECK (reported_cost_micros >= 0),
    ADD COLUMN reported_by uuid REFERENCES users (id) DEFERRABLE INITIALLY DEFERRED,
    ADD COLUMN reported_at timestamptz,
    ADD CONSTRAINT llm_calls_report_complete
        CHECK (num_nulls(reported_cost_micros, reported_by, reported_at) IN (0, 3)),
    ADD CONSTRAINT llm_calls_report_only_unknown
        CHECK (cost_micros IS NULL OR reported_cost_micros IS NULL);
