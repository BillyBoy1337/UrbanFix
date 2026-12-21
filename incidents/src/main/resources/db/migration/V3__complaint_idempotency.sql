ALTER TABLE complaint ADD COLUMN idempotency_key uuid;
UPDATE complaint SET idempotency_key=gen_random_uuid() WHERE idempotency_key IS NULL;
ALTER TABLE complaint ALTER COLUMN idempotency_key SET NOT NULL;
ALTER TABLE complaint ADD CONSTRAINT complaint_citizen_idempotency_key UNIQUE(citizen_id, idempotency_key);
