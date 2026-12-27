CREATE TABLE IF NOT EXISTS actor_credentials (
    id UUID PRIMARY KEY,
    actor_id VARCHAR(80) NOT NULL,
    role VARCHAR(20) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_actor_credentials_role CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_actor_credentials_actor_role
    ON actor_credentials (actor_id, role);
