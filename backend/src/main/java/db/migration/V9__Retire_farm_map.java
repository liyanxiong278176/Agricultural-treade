package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Preserve plot areas before deleting only map documents, map audits and map receipts. */
public class V9__Retire_farm_map extends BaseJavaMigration {
    @Override public void migrate(Context context) throws Exception {
        Connection connection=context.getConnection();
        ObjectMapper json=new ObjectMapper();
        Set<String> mapIds=new HashSet<>();
        Map<String,BigDecimal> missingAreas=new LinkedHashMap<>();
        Map<String,BigDecimal> plotAreas=new HashMap<>();
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT id,area_m2 FROM farm_plot")){
            while(rows.next())plotAreas.put(rows.getString(1),rows.getBigDecimal(2));
        }
        // Validate every fallback area first: no deletion or partial area update on ambiguity.
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT id,body_json FROM farm_document WHERE kind='layout'")){
            while(rows.next()){
                mapIds.add(rows.getString(1));
                JsonNode body=json.readTree(rows.getString(2));
                String plot=body.path("plotId").asText("");
                if(!plotAreas.containsKey(plot)||plotAreas.get(plot)!=null||body.path("area").isNull()||body.path("area").asText("").isBlank())continue;
                BigDecimal area;
                try{
                    area=new BigDecimal(body.path("area").asText());
                    if(area.signum()<0||area.scale()>6||area.compareTo(new BigDecimal("1000000000"))>0)throw new NumberFormatException();
                }catch(NumberFormatException error){throw new SQLException("旧地块面积无效，未清理平面图，请先核对地块："+plot,error);}
                BigDecimal prior=missingAreas.putIfAbsent(plot,area);
                if(prior!=null&&prior.compareTo(area)!=0)throw new SQLException("旧地块存在多个不同面积，未清理平面图，请先核对地块："+plot);
            }
        }
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT entity_id FROM audit_log WHERE action='FARM_LAYOUT'")){
            while(rows.next())mapIds.add(rows.getString(1));
        }
        List<String> mapCommands=new ArrayList<>();
        try(var query=connection.createStatement();var rows=query.executeQuery("SELECT id,result_json FROM farm_command")){
            while(rows.next()){
                JsonNode document=json.readTree(rows.getString(2)).path("document");
                boolean shape=Set.of("rect","polygon").contains(document.path("shape").asText())&&document.has("plotId");
                if(mapIds.contains(document.path("id").asText())||shape)mapCommands.add(rows.getString(1));
            }
        }
        try(var update=connection.prepareStatement("UPDATE farm_plot SET area_m2=?,revision=revision+1 WHERE id=? AND area_m2 IS NULL")){
            for(var area:missingAreas.entrySet()){update.setBigDecimal(1,area.getValue());update.setString(2,area.getKey());update.addBatch();}update.executeBatch();
        }
        try(var delete=connection.prepareStatement("DELETE FROM farm_command WHERE id=?")){
            for(String id:mapCommands){delete.setString(1,id);delete.addBatch();}delete.executeBatch();
        }
        try(var statement=connection.createStatement()){
            statement.executeUpdate("DELETE FROM audit_log WHERE action IN ('FARM_LAYOUT','FARM_MAP_PLOT')");
            statement.executeUpdate("DELETE FROM farm_document WHERE kind='layout'");
        }
    }
}
