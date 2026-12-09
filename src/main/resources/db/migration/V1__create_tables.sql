CREATE TABLE accounts (
    id              BIGSERIAL    PRIMARY KEY,
    owner_username  VARCHAR(50)  NOT NULL,
    account_number  VARCHAR(20)  NOT NULL UNIQUE,
    balance         BIGINT       NOT NULL CHECK (balance >= 0),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE transfers (
    id               BIGSERIAL    PRIMARY KEY,
    idempotency_key  VARCHAR(64)  NOT NULL,
    requested_by     VARCHAR(50)  NOT NULL,
    from_account_id  BIGINT       NOT NULL REFERENCES accounts(id),
    to_account_id    BIGINT       NOT NULL REFERENCES accounts(id),
    amount           BIGINT       NOT NULL CHECK (amount > 0),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_transfers_idempotency UNIQUE (requested_by, idempotency_key),
    CONSTRAINT ck_transfers_not_self CHECK (from_account_id <> to_account_id)
);

CREATE INDEX idx_transfers_from_created ON transfers (from_account_id, created_at);
CREATE INDEX idx_transfers_to_created   ON transfers (to_account_id, created_at);

CREATE TABLE audit_logs (
    id          BIGSERIAL     PRIMARY KEY,
    actor       VARCHAR(50)   NOT NULL,
    action      VARCHAR(50)   NOT NULL,
    detail      VARCHAR(500)  NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);