CREATE TABLE customers (
    id VARCHAR(80) PRIMARY KEY,
    display_name VARCHAR(160) NOT NULL
);

CREATE TABLE restaurants (
    id VARCHAR(80) PRIMARY KEY,
    display_name VARCHAR(160) NOT NULL,
    latitude NUMERIC(9, 6) NOT NULL,
    longitude NUMERIC(9, 6) NOT NULL,
    accepting_orders BOOLEAN NOT NULL
);

CREATE TABLE riders (
    id VARCHAR(80) PRIMARY KEY,
    display_name VARCHAR(160) NOT NULL,
    max_concurrent_orders INTEGER NOT NULL,
    active_order_count INTEGER NOT NULL,
    latitude NUMERIC(9, 6),
    longitude NUMERIC(9, 6),
    last_location_at TIMESTAMP(6) WITH TIME ZONE,
    online BOOLEAN NOT NULL,
    enabled BOOLEAN NOT NULL
);

CREATE TABLE orders (
    id UUID PRIMARY KEY,
    customer_id VARCHAR(80) NOT NULL,
    restaurant_id VARCHAR(80) NOT NULL,
    rider_id VARCHAR(80),
    total NUMERIC(12, 2) NOT NULL,
    status VARCHAR(24) NOT NULL,
    payment_status VARCHAR(16),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_orders_status CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT ck_orders_payment_status CHECK (payment_status IS NULL OR payment_status IN ('PENDING', 'SUCCEEDED', 'FAILED'))
);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    item_name VARCHAR(120) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id)
);

CREATE TABLE order_idempotency (
    id UUID PRIMARY KEY,
    customer_id VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    order_id UUID,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_order_idempotency_customer_key UNIQUE (customer_id, idempotency_key)
);

CREATE TABLE dispatch_jobs (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    current_offer_id UUID,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    next_attempt_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_dispatch_job_order UNIQUE (order_id),
    CONSTRAINT ck_dispatch_jobs_status CHECK (status IN ('QUEUED', 'OFFERED', 'COMPLETED'))
);

CREATE TABLE rider_offers (
    id UUID PRIMARY KEY,
    dispatch_job_id UUID NOT NULL,
    order_id UUID NOT NULL,
    rider_id VARCHAR(80) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_rider_offer_job_rider UNIQUE (dispatch_job_id, rider_id),
    CONSTRAINT ck_rider_offers_status CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'CANCELLED'))
);

CREATE TABLE payment_webhook_events (
    event_id VARCHAR(128) PRIMARY KEY,
    order_id UUID NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    processed_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE TABLE payment_webhook_requests (
    fingerprint VARCHAR(64) PRIMARY KEY,
    received_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
