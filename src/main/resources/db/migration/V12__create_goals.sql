CREATE TABLE goals (
    id            UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    name          VARCHAR(100)  NOT NULL,
    target_amount NUMERIC(15,2) CHECK (target_amount > 0),
    target_date   DATE,
    position      INTEGER       NOT NULL,
    completed_at  TIMESTAMP
);
