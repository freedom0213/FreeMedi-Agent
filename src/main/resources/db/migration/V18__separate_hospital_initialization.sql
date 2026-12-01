ALTER TABLE hospital_settings ADD COLUMN initialized_at TIMESTAMP(3) NULL;

UPDATE hospital_settings SET initialized_at = activated_at WHERE activated_at IS NOT NULL;
