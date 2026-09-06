package com.community.common;

import com.community.persistence.Db;
import org.springframework.stereotype.Service;

@Service
public class Notifications {
    private final Db db;
    public Notifications(Db db) { this.db = db; }
    public void send(long userId, String title, String content) {
        db.insert("INSERT INTO notifications(user_id,title,content) VALUES(#{p.user},#{p.title},#{p.content})", "user", userId, "title", title, "content", content.length()>2000?content.substring(0,1999)+"…":content);
    }
}
