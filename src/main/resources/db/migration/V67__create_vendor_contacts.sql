CREATE TABLE vendor_contacts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    email VARCHAR(254),
    mobile VARCHAR(40),
    designation VARCHAR(150),
    department VARCHAR(150),
    city VARCHAR(150),
    INDEX idx_vendor_contacts_vendor (vendor_id, id),
    CONSTRAINT fk_vendor_contacts_vendor FOREIGN KEY (vendor_id) REFERENCES vendors(id) ON DELETE CASCADE
);
