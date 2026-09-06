CREATE TABLE staff_permissions (
    user_id BIGINT NOT NULL,
    permission ENUM('FINANCE','INSPECTION','RESOURCE','DISPATCH') NOT NULL,
    PRIMARY KEY(user_id, permission),
    FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO staff_permissions(user_id,permission) SELECT id,'INSPECTION' FROM users WHERE role='STAFF';

CREATE TABLE household_members (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    identity ENUM('OWNER','TENANT','FAMILY') NOT NULL,
    status ENUM('PENDING','ACTIVE','REJECTED','LEFT','EXPIRED') NOT NULL DEFAULT 'PENDING',
    can_manage_bills BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at DATETIME NULL,
    reason VARCHAR(1000) NOT NULL DEFAULT '',
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    active_user_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='ACTIVE' THEN user_id ELSE NULL END) STORED,
    pending_user_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='PENDING' THEN user_id ELSE NULL END) STORED,
    UNIQUE KEY uq_household_active(active_user_id),
    UNIQUE KEY uq_household_pending(pending_user_id),
    FOREIGN KEY(user_id) REFERENCES users(id),
    FOREIGN KEY(house_id) REFERENCES houses(id),
    FOREIGN KEY(reviewed_by) REFERENCES users(id),
    INDEX idx_household_house(house_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO household_members(user_id,house_id,identity,status,can_manage_bills,reason,reviewed_at)
SELECT id,house_id,'OWNER','ACTIVE',TRUE,'一期房屋认证迁移',CURRENT_TIMESTAMP FROM users WHERE role='RESIDENT' AND house_id IS NOT NULL;

CREATE TABLE household_invitations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    house_id BIGINT NOT NULL,
    inviter_id BIGINT NOT NULL,
    invitee_id BIGINT NOT NULL,
    identity ENUM('OWNER','TENANT','FAMILY') NOT NULL,
    member_expires_at DATETIME NULL,
    expires_at DATETIME NOT NULL,
    status ENUM('PENDING','ACCEPTED','DECLINED','EXPIRED') NOT NULL DEFAULT 'PENDING',
    member_id BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(house_id) REFERENCES houses(id),
    FOREIGN KEY(inviter_id) REFERENCES users(id),
    FOREIGN KEY(invitee_id) REFERENCES users(id),
    FOREIGN KEY(member_id) REFERENCES household_members(id),
    INDEX idx_household_invitee(invitee_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE household_history (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    member_id BIGINT NOT NULL,
    actor_id BIGINT NULL,
    action VARCHAR(40) NOT NULL,
    note VARCHAR(2000) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(member_id) REFERENCES household_members(id),
    FOREIGN KEY(actor_id) REFERENCES users(id),
    INDEX idx_household_history(member_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE fee_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    unit VARCHAR(30) NOT NULL,
    unit_price DECIMAL(12,2) NOT NULL,
    quantity DECIMAL(12,3) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    status ENUM('DRAFT','APPROVED','DISABLED') NOT NULL DEFAULT 'DRAFT',
    version INT NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_fee_positive CHECK(unit_price>0 AND quantity>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_mutex (id INT PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO billing_mutex(id) VALUES(1);
CREATE TABLE billing_batches (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    period CHAR(7) NOT NULL,
    due_date DATE NOT NULL,
    status ENUM('PREVIEW','PUBLISHED') NOT NULL DEFAULT 'PREVIEW',
    new_item_count INT NOT NULL,
    duplicate_item_count INT NOT NULL,
    total_amount DECIMAL(14,2) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at DATETIME NULL,
    FOREIGN KEY(created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE bills (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    batch_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    period CHAR(7) NOT NULL,
    due_date DATE NOT NULL,
    status ENUM('PUBLISHED','SETTLED') NOT NULL DEFAULT 'PUBLISHED',
    original_amount DECIMAL(14,2) NOT NULL,
    total_amount DECIMAL(14,2) NOT NULL,
    paid_amount DECIMAL(14,2) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(batch_id) REFERENCES billing_batches(id),
    FOREIGN KEY(house_id) REFERENCES houses(id),
    UNIQUE KEY uq_batch_house(batch_id,house_id),
    INDEX idx_bills_house_period(house_id,period),
    CONSTRAINT chk_bill_amount CHECK(original_amount>=0 AND total_amount>=0 AND paid_amount>=0 AND paid_amount<=total_amount)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE billing_batch_lines (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    batch_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    rule_id BIGINT NOT NULL,
    rule_code VARCHAR(40) NOT NULL,
    rule_name VARCHAR(120) NOT NULL,
    rule_version INT NOT NULL,
    unit VARCHAR(30) NOT NULL,
    unit_price DECIMAL(12,2) NOT NULL,
    quantity DECIMAL(12,3) NOT NULL,
    amount DECIMAL(14,2) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    existing_bill_id BIGINT NULL,
    FOREIGN KEY(batch_id) REFERENCES billing_batches(id),
    FOREIGN KEY(house_id) REFERENCES houses(id),
    FOREIGN KEY(rule_id) REFERENCES fee_rules(id),
    FOREIGN KEY(existing_bill_id) REFERENCES bills(id),
    UNIQUE KEY uq_batch_line(batch_id,house_id,rule_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE bill_items (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    bill_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    period CHAR(7) NOT NULL,
    rule_id BIGINT NOT NULL,
    rule_code VARCHAR(40) NOT NULL,
    rule_name VARCHAR(120) NOT NULL,
    rule_version INT NOT NULL,
    unit VARCHAR(30) NOT NULL,
    unit_price DECIMAL(12,2) NOT NULL,
    quantity DECIMAL(12,3) NOT NULL,
    amount DECIMAL(14,2) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    FOREIGN KEY(bill_id) REFERENCES bills(id),
    FOREIGN KEY(house_id) REFERENCES houses(id),
    FOREIGN KEY(rule_id) REFERENCES fee_rules(id),
    UNIQUE KEY uq_house_period_rule(house_id,period,rule_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE payment_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    bill_id BIGINT NOT NULL,
    reference VARCHAR(120) NOT NULL UNIQUE,
    amount DECIMAL(14,2) NOT NULL,
    method ENUM('CASH','BANK_TRANSFER','OTHER') NOT NULL,
    received_at DATETIME NOT NULL,
    note VARCHAR(1000) NOT NULL DEFAULT '',
    status ENUM('PENDING','APPROVED','REJECTED','REVERSED') NOT NULL DEFAULT 'PENDING',
    registered_by BIGINT NOT NULL,
    reviewed_by BIGINT NULL,
    reason VARCHAR(1000) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at DATETIME NULL,
    FOREIGN KEY(bill_id) REFERENCES bills(id),
    FOREIGN KEY(registered_by) REFERENCES users(id),
    FOREIGN KEY(reviewed_by) REFERENCES users(id),
    CONSTRAINT chk_payment_positive CHECK(amount>0),
    INDEX idx_payment_status(status,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE bill_adjustments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    bill_id BIGINT NOT NULL,
    kind ENUM('CHARGE','PAYMENT_REVERSAL') NOT NULL,
    amount DECIMAL(14,2) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    actor_id BIGINT NOT NULL,
    payment_id BIGINT NULL UNIQUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY(bill_id) REFERENCES bills(id),
    FOREIGN KEY(actor_id) REFERENCES users(id),
    FOREIGN KEY(payment_id) REFERENCES payment_records(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE bill_disputes (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    bill_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    content VARCHAR(3000) NOT NULL,
    status ENUM('PENDING','REPLIED') NOT NULL DEFAULT 'PENDING',
    reply VARCHAR(3000) NULL,
    replied_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    replied_at DATETIME NULL,
    pending_bill_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='PENDING' THEN bill_id ELSE NULL END) STORED,
    UNIQUE KEY uq_pending_bill_dispute(pending_bill_id),
    FOREIGN KEY(bill_id) REFERENCES bills(id),
    FOREIGN KEY(resident_id) REFERENCES users(id),
    FOREIGN KEY(replied_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
