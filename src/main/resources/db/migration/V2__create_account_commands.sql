CREATE TABLE account_commands (
    command_id UUID PRIMARY KEY,
    operation VARCHAR(16) NOT NULL,
    account_id UUID NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    result_status VARCHAR(32) NOT NULL,
    result_balance NUMERIC(19, 4),
    reason VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_account_commands_account
        FOREIGN KEY (account_id) REFERENCES accounts(id)
);

CREATE INDEX idx_account_commands_account_id ON account_commands(account_id);
