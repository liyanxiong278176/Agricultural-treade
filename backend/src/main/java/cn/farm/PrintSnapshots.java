package cn.farm;

import static cn.farm.Domain.*;
import static cn.farm.Store.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class PrintSnapshots {
    final Store db;final DailyReview daily;
    public PrintSnapshots(Store db,DailyReview daily){this.db=db;this.daily=daily;}
    public Object list(LocalDate date){return db.rows("SELECT s.id,s.work_date,s.group_id,s.created_at,u.display_name AS creator_name FROM daily_print_snapshot s JOIN farm_user u ON u.id=s.created_by WHERE s.work_date=? ORDER BY s.created_at DESC,s.id",date);}
    @SuppressWarnings("unchecked")
    public Object compare(String id,Actor actor){
        var row=db.one("SELECT * FROM daily_print_snapshot WHERE id=?",id);
        return db.tx.execute(tx->{
            Map<String,Object> old=db.json.read(str(row,"snapshot_json"),Map.class);
            Map<String,Object> current=(Map<String,Object>)daily.day(LocalDate.parse(str(row,"work_date")),actor);
            var baseVersions=new HashMap<String,Integer>();var workerIds=new HashSet<String>();var recordIds=new HashSet<String>();var productIds=new HashSet<String>();
            for(var w:(List<Map<String,Object>>)old.get("workers")){workerIds.add(str(w,"workerId"));for(var r:(List<Map<String,Object>>)w.get("records")){recordIds.add(str(r,"id"));productIds.add(str(r,"product_id"));baseVersions.put(str(r,"id"),((Number)r.get("version")).intValue());}}
            var selected=((List<Map<String,Object>>)current.get("workers")).stream().filter(w->workerIds.contains(str(w,"workerId"))).toList();
            for(var w:selected)for(var r:(List<Map<String,Object>>)w.get("records")){recordIds.add(str(r,"id"));productIds.add(str(r,"product_id"));baseVersions.putIfAbsent(str(r,"id"),0);}
            var copy=new LinkedHashMap<>(current);copy.put("workers",selected);
            var baseline=new HashSet<>((List<String>)old.getOrDefault("baselineAuditIds",List.of()));
            var ids=new HashSet<>(recordIds);ids.addAll(productIds);var logs=new ArrayList<Map<String,Object>>();
            for(var log:db.rows("SELECT l.*,u.display_name AS actor_name FROM audit_log l JOIN farm_user u ON u.id=l.actor_id WHERE l.created_at>=? ORDER BY l.created_at,l.id",row.get("created_at")))if(ids.contains(str(log,"entity_id"))){
                Map<String,Object> after=db.json.read(str(log,"after_json"),Map.class);
                if(after==null||baseline.contains(str(log,"id")))continue;
                String entity=str(log,"entity_id");
                if(recordIds.contains(entity)&&after.get("version") instanceof Number v&&v.intValue()>baseVersions.get(entity))logs.add(log);
                else if(productIds.contains(entity)&&str(log,"action").equals("PUBLISH_RULE"))logs.add(log);
            }
            return Map.of("snapshot",old,"current",copy,"changes",logs);
        });
    }
}
