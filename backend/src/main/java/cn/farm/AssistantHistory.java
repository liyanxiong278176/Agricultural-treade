package cn.farm;

import java.util.*;
import org.springframework.stereotype.Repository;
import static cn.farm.Domain.*;
import static cn.farm.Store.*;

@Repository
class AssistantHistory {
    record Message(String turnId, int number, String speaker, String content, String status, Object sources,
                   String parentTurnId, String thinking, Object webSources, Object attachments, Object options) {}
    private final Store db;

    AssistantHistory(Store db) { this.db = db; }

    List<Map<String,Object>> list(Actor actor, int page) {
        if (page < 1 || page > 1000000) throw new Problem(400, "会话页码无效");
        return db.rows("""
                SELECT id,title,updated_at FROM assistant_conversation
                WHERE owner_id=? AND (owner_role<> 'ADMIN' OR ?)
                ORDER BY updated_at DESC,id LIMIT 40 OFFSET ?
                """, actor.id(), actor.admin(), (page - 1L) * 40);
    }

    Map<String,Object> create(Actor actor) {
        String id = id();
        db.jdbc.update("INSERT INTO assistant_conversation(id,owner_id,owner_role,title) VALUES(?,?,?,?)",
                id, actor.id(), actor.role(), "新会话");
        return owned(actor, id);
    }

    Map<String,Object> owned(Actor actor, String id) {
        return db.one("""
                SELECT id,title,updated_at FROM assistant_conversation
                WHERE id=? AND owner_id=? AND (owner_role<>'ADMIN' OR ?)
                """, id, actor.id(), actor.admin());
    }

    boolean delete(Actor actor, String id) {
        return db.jdbc.update("DELETE FROM assistant_conversation WHERE id=? AND owner_id=?", id, actor.id()) == 1;
    }

    List<Message> all(Actor actor, String id) {
        owned(actor, id);
        var rows = db.rows("""
                SELECT turn_id,turn_number,speaker,content,status,sources_json,parent_turn,thinking,web_sources,options_json
                FROM assistant_message m JOIN assistant_conversation c ON c.id=m.conversation_id
                WHERE m.conversation_id=? AND c.owner_id=? AND (c.owner_role<>'ADMIN' OR ?)
                ORDER BY m.turn_number,m.speaker DESC
                """, id, actor.id(), actor.admin());
        String previous = "", current = "";
        var result = new ArrayList<Message>();
        for (var r : rows) {
            if (!str(r,"turn_id").equals(current)) { previous = current; current = str(r,"turn_id"); }
            String parent = str(r,"parent_turn");
            if (parent.equals("__legacy__")) parent = previous;
            var attachments = db.rows("SELECT id,name,media_type,byte_size FROM assistant_attachment WHERE conversation_id=? AND turn_id=?", id, current);
            result.add(new Message(current, ((Number) r.get("turn_number")).intValue(), str(r,"speaker"),
                    str(r,"content"), str(r,"status"), db.json.read(str(r,"sources_json"),List.class), parent,
                    str(r,"thinking"), parseList(str(r,"web_sources")), attachments,
                    str(r,"options_json").isBlank() ? Map.of() : db.json.read(str(r,"options_json"),Map.class)));
        }
        return result;
    }

    private Object parseList(String value) { return value.isBlank() ? List.of() : db.json.read(value,List.class); }

    List<Message> messages(Actor actor, String id, int before, int turns) {
        var all = all(actor,id);
        String leaf = str(db.one("SELECT active_turn FROM assistant_conversation WHERE id=?",id),"active_turn");
        if (leaf.isEmpty() && !all.isEmpty()) leaf = all.getLast().turnId();
        var parents = new HashMap<String,String>();
        for (var m : all) parents.put(m.turnId(),m.parentTurnId());
        var path = new HashSet<String>();
        while (!leaf.isEmpty() && path.add(leaf)) leaf = parents.getOrDefault(leaf,"");
        var filtered = all.stream().filter(m -> path.contains(m.turnId()) && m.number()<before).toList();
        return filtered.subList(Math.max(0,filtered.size()-turns*2),filtered.size());
    }

    void rename(Actor actor, String id, String title) {
        owned(actor,id);
        if (title == null || title.isBlank() || title.length()>120) throw new Problem(400,"会话名称须为 1 至 120 字");
        db.jdbc.update("UPDATE assistant_conversation SET title=?,updated_at=CURRENT_TIMESTAMP(6) WHERE id=?",title.strip(),id);
    }

    void select(Actor actor, String id, String turn) {
        owned(actor,id);
        var messages=all(actor,id).stream().filter(m->m.speaker().equals("user")).toList();
        if(messages.stream().noneMatch(m->m.turnId().equals(turn)))throw new Problem(404,"分支不存在");
        String leaf=turn;
        var visited=new HashSet<String>();
        while(visited.add(leaf)) {
            String current=leaf;
            var child=messages.stream().filter(m->m.parentTurnId().equals(current)).max(Comparator.comparingInt(Message::number));
            if(child.isEmpty())break;leaf=child.get().turnId();
        }
        db.jdbc.update("UPDATE assistant_conversation SET active_turn=? WHERE id=?",leaf,id);
    }

    void begin(Actor actor, String id, String turnId, String text) {
        begin(actor,id,turnId,text,null,List.of(),Map.of());
    }

    void begin(Actor actor, String id, String turnId, String text, String parent, List<String> files, Object options) {
        db.tx.executeWithoutResult(transaction -> {
            var conversation = db.one("""
                    SELECT title FROM assistant_conversation WHERE id=? AND owner_id=?
                    AND (owner_role<>'ADMIN' OR ?) FOR UPDATE
                    """, id, actor.id(), actor.admin());
            if (db.exists("SELECT 1 FROM assistant_message WHERE conversation_id=? AND turn_id=?", id, turnId))
                throw new Problem(409, "这条消息已提交，请刷新会话");
            int number = db.jdbc.queryForObject("""
                    SELECT COALESCE(MAX(turn_number),0)+1 FROM assistant_message WHERE conversation_id=?
                    """, Integer.class, id);
            String previous = parent;
            if (previous == null) {
                var path = messages(actor,id,Integer.MAX_VALUE,1);
                previous = path.isEmpty() ? "" : path.getLast().turnId();
            }
            if (!previous.isEmpty() && !db.exists("SELECT 1 FROM assistant_message WHERE conversation_id=? AND turn_id=?",id,previous))
                throw new Problem(404,"原消息不存在");
            if (files.size()>50 || new HashSet<>(files).size()!=files.size()) throw new Problem(400,"附件数量无效");
            for (String file : files) {
                var attachment=db.one("SELECT provider_id FROM assistant_attachment WHERE id=? AND conversation_id=? FOR UPDATE",file,id);
                if(str(attachment,"provider_id").isEmpty())throw new Problem(409,"附件仍在处理中");
            }
            String title = number == 1 ? text.lines().findFirst().orElse("新会话").strip() : str(conversation, "title");
            title = title.substring(0, title.offsetByCodePoints(0, Math.min(36, title.codePointCount(0, title.length()))));
            db.jdbc.update("""
                    UPDATE assistant_conversation SET title=?,updated_at=CURRENT_TIMESTAMP(6),
                    owner_role=CASE WHEN ? THEN 'ADMIN' ELSE owner_role END WHERE id=?
                    """, title, actor.admin(), id);
            db.jdbc.update("""
                    INSERT INTO assistant_message(conversation_id,turn_id,turn_number,speaker,content,status,sources_json)
                    VALUES(?,?,?,'user',?,'DONE','[]'),(?,?,?,'assistant','','INTERRUPTED','[]')
                    """, id, turnId, number, text, id, turnId, number);
            db.jdbc.update("UPDATE assistant_message SET parent_turn=?,options_json=? WHERE conversation_id=? AND turn_id=?",previous,db.json.write(options),id,turnId);
            // Reusing a previously sent attachment creates a metadata copy; the original branch remains intact.
            for (String file : files) {
                var old = db.one("SELECT turn_id FROM assistant_attachment WHERE id=? AND conversation_id=?",file,id);
                if (str(old,"turn_id").isEmpty()) db.jdbc.update("UPDATE assistant_attachment SET turn_id=? WHERE id=?",turnId,file);
                else {
                    String copy=Store.id();
                    db.jdbc.update("INSERT INTO assistant_attachment(id,conversation_id,turn_id,name,media_type,byte_size,original,provider_id) SELECT ?,conversation_id,?,name,media_type,byte_size,original,provider_id FROM assistant_attachment WHERE id=?",copy,turnId,file);
                    db.jdbc.update("INSERT INTO assistant_attachment_chunk(attachment_id,chunk_number,data) SELECT ?,chunk_number,data FROM assistant_attachment_chunk WHERE attachment_id=?",copy,file);
                }
            }
            db.jdbc.update("UPDATE assistant_conversation SET active_turn=? WHERE id=?",turnId,id);
        });
    }

    void extras(String id,String turn,String thinking,Object sources) {
        db.jdbc.update("UPDATE assistant_message SET thinking=?,web_sources=? WHERE conversation_id=? AND turn_id=? AND speaker='assistant'",thinking,db.json.write(sources),id,turn);
    }

    void finish(String id, String turnId, String text, String status, List<AssistantQueries.Source> sources) {
        db.jdbc.update("""
                UPDATE assistant_message SET content=?,status=?,sources_json=?
                WHERE conversation_id=? AND turn_id=? AND speaker='assistant'
                """, text, status, db.json.write(sources), id, turnId);
    }
}
