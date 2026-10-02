CREATE TABLE external_service_call (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    service_key varchar(30) NOT NULL CHECK(service_key IN ('VISION_AI','ASR')),
    status varchar(12) NOT NULL CHECK(status IN ('SUCCEEDED','FAILED')),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX external_service_call_key_time ON external_service_call(service_key,created_at DESC);
