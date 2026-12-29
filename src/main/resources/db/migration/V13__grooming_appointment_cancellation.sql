-- ==========================================
-- Grooming appointment cancellation
-- ==========================================

ALTER TABLE grooming_request
    ADD COLUMN cancellation_reason TEXT,
    ADD COLUMN canceled_at TIMESTAMP WITH TIME ZONE;


-- Allow canceled appointments.

ALTER TABLE grooming_request
DROP CONSTRAINT chk_grooming_request_status,
    ADD CONSTRAINT chk_grooming_request_status
        CHECK (
            status IN (
                'PENDING',
                'SCHEDULED',
                'DENIED',
                'COMPLETED',
                'CANCELED'
            )
        );


-- Preserve appointment information
-- for canceled appointments.

ALTER TABLE grooming_request
DROP CONSTRAINT chk_grooming_request_appointment,
    ADD CONSTRAINT chk_grooming_request_appointment
        CHECK (
            status NOT IN (
                'SCHEDULED',
                'COMPLETED',
                'CANCELED'
            )
            OR (
                appointment_date IS NOT NULL
                AND appointment_time IS NOT NULL
            )
        );


-- Require cancellation information.

ALTER TABLE grooming_request
    ADD CONSTRAINT chk_grooming_request_cancellation
        CHECK (
            status <> 'CANCELED'
                OR (
                cancellation_reason IS NOT NULL
                    AND CHAR_LENGTH(TRIM(cancellation_reason))
                    BETWEEN 1 AND 500
                    AND canceled_at IS NOT NULL
                )
            );