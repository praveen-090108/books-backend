ALTER TABLE lead_submissions ADD COLUMN resource_status VARCHAR(24);

CREATE TABLE lead_resource_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    submission_id BIGINT NOT NULL,
    previous_status VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    remarks VARCHAR(4000) NOT NULL,
    changed_by VARCHAR(160) NOT NULL,
    changed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_resource_status_submission FOREIGN KEY (submission_id) REFERENCES lead_submissions(id),
    KEY idx_resource_status_history (submission_id, id)
);
