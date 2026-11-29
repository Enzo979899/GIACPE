CREATE TABLE activation_invitations (
                                        user_id UUID PRIMARY KEY REFERENCES users (id),
                                        token_hash CHAR(64) NOT NULL UNIQUE,
                                        expires_at TIMESTAMPTZ NOT NULL,
                                        consumed_at TIMESTAMPTZ
);

CREATE TABLE audit_events (
                              id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                              event_type VARCHAR(60) NOT NULL,
                              actor_user_id UUID NOT NULL REFERENCES users (id),
                              subject_user_id UUID NOT NULL REFERENCES users (id),
                              occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
