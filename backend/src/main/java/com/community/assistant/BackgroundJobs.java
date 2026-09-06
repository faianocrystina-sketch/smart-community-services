package com.community.assistant;

import com.community.auth.Actor;
import com.community.common.*;
import com.community.persistence.Db;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/** Durable leases and bounded backoff for the single-service scheduled workers. */
@Component
public class BackgroundJobs {
    private final Db db;
    private final TransactionTemplate tx;

    public BackgroundJobs(Db db, TransactionTemplate tx) {
        this.db = db;
        this.tx = tx;
    }

    public void run(String key, Runnable task) {
        if (!key.matches("[a-z][a-z0-9-]{1,79}"))
            throw new IllegalArgumentException("Invalid job key");
        String token = UUID.randomUUID().toString();
        boolean claimed =
                Boolean.TRUE.equals(
                        tx.execute(
                                status -> {
                                    db.update(
                                            "INSERT IGNORE INTO background_jobs(job_key)"
                                                    + " VALUES(#{p.key})",
                                            "key",
                                            key);
                                    var row =
                                            db.one(
                                                    "SELECT * FROM background_jobs WHERE"
                                                            + " job_key=#{p.key} FOR UPDATE",
                                                    "key",
                                                    key);
                                    var now = LocalDateTime.now();
                                    if (((LocalDateTime) row.get("nextRunAt")).isAfter(now)
                                            || row.get("leaseUntil") instanceof LocalDateTime lease
                                                    && lease.isAfter(now)) return false;
                                    db.update(
                                            "UPDATE background_jobs SET"
                                                + " status='RUNNING',started_at=#{p.now},lease_until=#{p.lease},lease_token=#{p.token},attempts=attempts+1"
                                                + " WHERE job_key=#{p.key}",
                                            "key",
                                            key,
                                            "token",
                                            token,
                                            "now",
                                            now,
                                            "lease",
                                            now.plusMinutes(10));
                                    return true;
                                }));
        if (!claimed) return;
        try {
            task.run();
            db.update(
                    "UPDATE background_jobs SET"
                        + " status='SUCCESS',attempts=0,last_error='',lease_until=NULL,lease_token=NULL,completed_at=CURRENT_TIMESTAMP,next_run_at=#{p.next}"
                        + " WHERE job_key=#{p.key} AND lease_token=#{p.token}",
                    "key",
                    key,
                    "token",
                    token,
                    "next",
                    LocalDateTime.now().plusSeconds(60));
        } catch (RuntimeException error) {
            var row =
                    db.one(
                            "SELECT attempts FROM background_jobs WHERE job_key=#{p.key}",
                            "key",
                            key);
            int attempts = ((Number) row.get("attempts")).intValue();
            long delay = Math.min(3600, 60L * (1L << Math.min(attempts - 1, 6)));
            db.update(
                    "UPDATE background_jobs SET"
                        + " status='FAILED',lease_until=NULL,lease_token=NULL,last_error=#{p.error},completed_at=CURRENT_TIMESTAMP,next_run_at=#{p.next}"
                        + " WHERE job_key=#{p.key} AND lease_token=#{p.token}",
                    "key",
                    key,
                    "token",
                    token,
                    "error",
                    error.getClass().getSimpleName() + "；请检查服务日志或重试",
                    "next",
                    LocalDateTime.now().plusSeconds(delay));
        }
    }

    @RestController
    @RequestMapping("/api/v1/operations/jobs")
    public static class Controller {
        private final Db db;
        private final Actor actor;

        public Controller(Db db, Actor actor) {
            this.db = db;
            this.actor = actor;
        }

        @GetMapping
        public Object list() {
            actor.role("ADMIN");
            return db.list("SELECT * FROM background_jobs ORDER BY job_key");
        }

        @PostMapping("/{key}/retry")
        public Object retry(@PathVariable String key) {
            actor.role("ADMIN");
            Input.required(
                    db.one(
                            "SELECT job_key FROM background_jobs WHERE job_key=#{p.key}",
                            "key",
                            key));
            db.update(
                    "UPDATE background_jobs SET next_run_at=CURRENT_TIMESTAMP,attempts=0 WHERE"
                            + " job_key=#{p.key}",
                    "key",
                    key);
            return Map.of("message", "已安排下一轮重试，运行中的任务会先完成");
        }
    }
}
