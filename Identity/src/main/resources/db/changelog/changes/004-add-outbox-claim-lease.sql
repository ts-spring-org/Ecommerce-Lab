--liquibase formatted sql

--changeset identity-team:004-add-outbox-claim-lease
ALTER TABLE outbox_events
    ADD COLUMN claim_token UUID,
    ADD COLUMN claimed_until TIMESTAMPTZ;

CREATE INDEX idx_outbox_events_expired_claims
    ON outbox_events(claimed_until)
    WHERE published_at IS NULL
      AND claim_token IS NOT NULL;
