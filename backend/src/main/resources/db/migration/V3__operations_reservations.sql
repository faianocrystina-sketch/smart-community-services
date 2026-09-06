CREATE TABLE assets (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(40) NOT NULL UNIQUE, name VARCHAR(120) NOT NULL,
 category VARCHAR(30) NOT NULL, location VARCHAR(200) NOT NULL, status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
 description TEXT NOT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
ALTER TABLE repairs ADD COLUMN asset_id BIGINT NULL, ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'RESIDENT',
 ADD COLUMN priority VARCHAR(20) NOT NULL DEFAULT 'NORMAL', ADD COLUMN due_at DATETIME NULL,
 ADD COLUMN paused_at DATETIME NULL, ADD COLUMN paused_seconds BIGINT NOT NULL DEFAULT 0,
 ADD FOREIGN KEY(asset_id) REFERENCES assets(id), ADD INDEX idx_repair_asset(asset_id,created_at);
UPDATE repairs SET due_at=DATE_ADD(created_at,INTERVAL 48 HOUR) WHERE due_at IS NULL;
CREATE TABLE repair_pauses (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, repair_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 reason VARCHAR(1000) NOT NULL, resume_reason VARCHAR(1000), started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 ended_at DATETIME NULL, FOREIGN KEY(repair_id) REFERENCES repairs(id), FOREIGN KEY(actor_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE staff_duty (
 user_id BIGINT PRIMARY KEY, service_area VARCHAR(200) NOT NULL DEFAULT '*', starts_at TIME NOT NULL,
 ends_at TIME NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE, FOREIGN KEY(user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE inspection_templates (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE inspection_template_items (
 template_id BIGINT NOT NULL, item_index INT NOT NULL, label VARCHAR(200) NOT NULL, required_photo BOOLEAN NOT NULL DEFAULT FALSE,
 PRIMARY KEY(template_id,item_index), FOREIGN KEY(template_id) REFERENCES inspection_templates(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE inspection_plans (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, asset_id BIGINT NOT NULL, template_id BIGINT NOT NULL,
 assignee_id BIGINT NOT NULL, start_date DATE NOT NULL, interval_days INT NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 FOREIGN KEY(asset_id) REFERENCES assets(id), FOREIGN KEY(template_id) REFERENCES inspection_templates(id), FOREIGN KEY(assignee_id) REFERENCES users(id),
 CHECK(interval_days BETWEEN 1 AND 365)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE inspection_tasks (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, plan_id BIGINT NOT NULL, asset_id BIGINT NOT NULL, template_id BIGINT NOT NULL,
 assignee_id BIGINT NOT NULL, cycle_date DATE NOT NULL, kind VARCHAR(20) NOT NULL DEFAULT 'ROUTINE',
 source_repair_id BIGINT NULL, generation_key VARCHAR(120) NOT NULL UNIQUE, status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 skip_reason VARCHAR(1000), completed_at DATETIME NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(plan_id) REFERENCES inspection_plans(id), FOREIGN KEY(asset_id) REFERENCES assets(id),
 FOREIGN KEY(template_id) REFERENCES inspection_templates(id), FOREIGN KEY(assignee_id) REFERENCES users(id),
 FOREIGN KEY(source_repair_id) REFERENCES repairs(id), INDEX idx_inspection_due(assignee_id,status,cycle_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE inspection_results (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, task_id BIGINT NOT NULL, item_index INT NOT NULL, outcome VARCHAR(20) NOT NULL,
 note VARCHAR(2000) NOT NULL DEFAULT '', repair_id BIGINT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE KEY uq_inspection_result(task_id,item_index), FOREIGN KEY(task_id) REFERENCES inspection_tasks(id), FOREIGN KEY(repair_id) REFERENCES repairs(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
ALTER TABLE attachments ADD COLUMN inspection_result_id BIGINT NULL, ADD FOREIGN KEY(inspection_result_id) REFERENCES inspection_results(id);
CREATE TABLE service_incidents (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, title VARCHAR(120) NOT NULL, summary TEXT NOT NULL, asset_id BIGINT NULL,
 public_visible BOOLEAN NOT NULL DEFAULT FALSE, status VARCHAR(20) NOT NULL DEFAULT 'OPEN', result TEXT,
 created_by BIGINT NOT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, closed_at DATETIME,
 FOREIGN KEY(asset_id) REFERENCES assets(id), FOREIGN KEY(created_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE incident_repairs (
 incident_id BIGINT NOT NULL, repair_id BIGINT NOT NULL UNIQUE, linked_by BIGINT NOT NULL,
 PRIMARY KEY(incident_id,repair_id), FOREIGN KEY(incident_id) REFERENCES service_incidents(id),
 FOREIGN KEY(repair_id) REFERENCES repairs(id), FOREIGN KEY(linked_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE resources (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, name VARCHAR(120) NOT NULL, location VARCHAR(200) NOT NULL, description TEXT NOT NULL,
 people_capacity INT NOT NULL, slot_minutes INT NOT NULL, capacity INT NOT NULL DEFAULT 1,
 open_time TIME NOT NULL, close_time TIME NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 CHECK(people_capacity>0 AND capacity>0 AND slot_minutes IN (30,60))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE resource_slots (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, resource_id BIGINT NOT NULL, starts_at DATETIME NOT NULL, ends_at DATETIME NOT NULL,
 capacity INT NOT NULL, occupied INT NOT NULL DEFAULT 0, status VARCHAR(20) NOT NULL DEFAULT 'OPEN', close_reason VARCHAR(1000),
 UNIQUE KEY uq_resource_time(resource_id,starts_at), FOREIGN KEY(resource_id) REFERENCES resources(id),
 CHECK(occupied>=0 AND occupied<=capacity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE reservations (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, resource_id BIGINT NOT NULL, resident_id BIGINT NOT NULL, people INT NOT NULL,
 purpose VARCHAR(500) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED', created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 cancelled_at DATETIME NULL, FOREIGN KEY(resource_id) REFERENCES resources(id), FOREIGN KEY(resident_id) REFERENCES users(id),
 INDEX idx_reservation_user(resident_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE reservation_slots (
 reservation_id BIGINT NOT NULL, slot_id BIGINT NOT NULL, PRIMARY KEY(reservation_id,slot_id),
 FOREIGN KEY(reservation_id) REFERENCES reservations(id), FOREIGN KEY(slot_id) REFERENCES resource_slots(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE reservation_waitlists (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, resource_id BIGINT NOT NULL, resident_id BIGINT NOT NULL, people INT NOT NULL,
 purpose VARCHAR(500) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'WAITING', expires_at DATETIME NULL, reservation_id BIGINT NULL,
 created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(resource_id) REFERENCES resources(id),
 FOREIGN KEY(resident_id) REFERENCES users(id), FOREIGN KEY(reservation_id) REFERENCES reservations(id), INDEX idx_waitlist(resource_id,status,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE waitlist_slots (
 waitlist_id BIGINT NOT NULL, slot_id BIGINT NOT NULL, PRIMARY KEY(waitlist_id,slot_id),
 FOREIGN KEY(waitlist_id) REFERENCES reservation_waitlists(id), FOREIGN KEY(slot_id) REFERENCES resource_slots(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE reservation_checkins (
 reservation_id BIGINT PRIMARY KEY, checked_by BIGINT NOT NULL, checked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(reservation_id) REFERENCES reservations(id), FOREIGN KEY(checked_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
ALTER TABLE activities ADD COLUMN resource_id BIGINT NULL, ADD FOREIGN KEY(resource_id) REFERENCES resources(id);
CREATE TABLE activity_resource_slots (
 activity_id BIGINT NOT NULL, slot_id BIGINT NOT NULL, occupied BOOLEAN NOT NULL DEFAULT TRUE, PRIMARY KEY(activity_id,slot_id),
 FOREIGN KEY(activity_id) REFERENCES activities(id), FOREIGN KEY(slot_id) REFERENCES resource_slots(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE complaint_records (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, complaint_id BIGINT NOT NULL, actor_id BIGINT NOT NULL, kind VARCHAR(30) NOT NULL,
 content TEXT NOT NULL, satisfied BOOLEAN NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(complaint_id) REFERENCES complaints(id), FOREIGN KEY(actor_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
ALTER TABLE attachments ADD COLUMN complaint_record_id BIGINT NULL, ADD FOREIGN KEY(complaint_record_id) REFERENCES complaint_records(id);
CREATE TABLE operation_alerts (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, alert_key VARCHAR(120) NOT NULL UNIQUE, type VARCHAR(30) NOT NULL,
 title VARCHAR(200) NOT NULL, evidence TEXT NOT NULL, related_id BIGINT NOT NULL, threshold_value INT NOT NULL,
 status VARCHAR(20) NOT NULL DEFAULT 'OPEN', result TEXT, handled_by BIGINT NULL, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 closed_at DATETIME NULL, FOREIGN KEY(handled_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
