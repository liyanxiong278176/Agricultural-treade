package db.migration;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Delete retired production documents only after sales references and harvest allocations are mapped. */
public class V15__Retire_production_management extends BaseJavaMigration {
    private final ObjectMapper json=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final Map<String,ObjectNode> batches=new HashMap<>();
    private final Map<String,String> aliases=new LinkedHashMap<>();
    private static final Set<String> RETIRED=Set.of("batch","activity","expense");
    record Document(String id,String kind,ObjectNode body) {}
    record Allocation(String record,String group,String plot,String groupName,String plotName,ObjectNode inputs) {}
    String text(JsonNode value,String key){return value.path(key).asText("");}
    BigDecimal number(JsonNode value){return value==null||value.isNull()?BigDecimal.ZERO:new BigDecimal(value.asText());}
    String canonical(String source)throws SQLException {
        if(source.contains("~"))return source;
        if(aliases.containsKey(source))return aliases.get(source);
        String[] parts=source.split("@",-1);ObjectNode batch=parts.length==2?batches.get(parts[0]):null;
        if(batch==null)throw new SQLException("无法确定原送货来源，未删除生产资料："+source);
        try{java.time.LocalDate.parse(parts[1]);}catch(Exception e){throw new SQLException("原采收日期无效："+source,e);}
        String key=text(batch,"plotId")+"~"+text(batch,"productId")+"@"+parts[1];aliases.put(source,key);return key;
    }
    void mapSources(JsonNode node)throws SQLException {
        if(node instanceof ObjectNode object){
            if(object.hasNonNull("lotId")&&!text(object,"lotId").isBlank())object.put("lotId",canonical(text(object,"lotId")));
            var values=new ArrayList<JsonNode>();object.elements().forEachRemaining(values::add);for(var child:values)mapSources(child);
        }else if(node.isArray())for(var child:node)mapSources(child);
    }
    ObjectNode normalize(ObjectNode input,JsonNode rule)throws SQLException {
        String unit=text(input,"weightUnit");BigDecimal factor=switch(unit){case "","kg"->BigDecimal.ONE;case "jin"->new BigDecimal("0.5");case "g"->new BigDecimal("0.001");default->throw new SQLException("无法换算历史地块数量单位");};
        ObjectNode value=input.deepCopy();value.remove("weighings");
        if(value.hasNonNull("totalWeight"))value.put("totalWeight",number(value.get("totalWeight")).multiply(factor));
        if(value.get("quantities") instanceof ObjectNode quantities)for(var stage:rule.path("stages")){
            String key=text(stage,"key");if("WEIGHT".equals(text(stage,"type"))&&quantities.hasNonNull(key))quantities.put(key,number(quantities.get(key)).multiply(factor));
        }
        value.put("weightUnit","kg");return value;
    }
    void merge(ObjectNode target,ObjectNode other){
        ObjectNode quantities=target.withObject("quantities");other.path("quantities").fields().forEachRemaining(e->quantities.put(e.getKey(),number(quantities.get(e.getKey())).add(number(e.getValue()))));
        if(target.hasNonNull("totalWeight")||other.hasNonNull("totalWeight"))target.put("totalWeight",number(target.get("totalWeight")).add(number(other.get("totalWeight"))));
    }
    @Override public void migrate(Context context)throws Exception {
        Connection connection=context.getConnection();var documents=new ArrayList<Document>();var retiredIds=new HashSet<String>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT id,kind,body_json FROM farm_document ORDER BY created_at,id")){
            while(rows.next()){
                var document=new Document(rows.getString(1),rows.getString(2),(ObjectNode)json.readTree(rows.getString(3)));documents.add(document);
                if(RETIRED.contains(document.kind()))retiredIds.add(document.id());
                if(document.kind().equals("batch"))batches.put(document.id(),document.body());
            }
        }
        var allocations=new LinkedHashMap<List<String>,Allocation>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT p.*,r.product_id,r.work_date FROM record_plot p JOIN harvest_record r ON r.id=p.record_id ORDER BY p.record_id,p.group_id,p.plot_id,p.batch_id")){
            while(rows.next()){
                String record=rows.getString("record_id"),group=rows.getString("group_id"),plot=rows.getString("plot_id"),date=rows.getString("work_date"),batch=rows.getString("batch_id");
                if(!batch.isBlank()){
                    String mapped=canonical(batch+"@"+date),expected=plot+"~"+rows.getString("product_id")+"@"+date;
                    if(!mapped.equals(expected))throw new SQLException("旧种植批次与采摘归属不符，未删除资料："+record);
                }
                JsonNode rule;
                try(var query=connection.prepareStatement("SELECT rule_json FROM price_rule WHERE product_id=? AND effective_date<=? AND (end_date IS NULL OR end_date>=?) ORDER BY revision DESC LIMIT 1")){
                    query.setString(1,rows.getString("product_id"));query.setString(2,date);query.setString(3,date);try(var rules=query.executeQuery()){if(!rules.next())throw new SQLException("历史采摘缺少计价规则，未合并数量："+record);rule=json.readTree(rules.getString(1));}
                }
                ObjectNode inputs=normalize((ObjectNode)json.readTree(rows.getString("inputs_json")),rule);var key=List.of(record,group,plot);var prior=allocations.get(key);
                if(prior==null)allocations.put(key,new Allocation(record,group,plot,rows.getString("group_name"),rows.getString("plot_name"),inputs));else merge(prior.inputs(),inputs);
            }
        }
        // Resolve every reference before issuing destructive statements. Financial amounts and line IDs are untouched.
        for(var document:documents)if(!RETIRED.contains(document.kind()))mapSources(document.body());
        var receipts=new LinkedHashMap<String,String>();var retiredReceipts=new ArrayList<String>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT id,result_json FROM farm_command")){
            while(rows.next()){
                JsonNode result=json.readTree(rows.getString(2));
                if(retiredIds.contains(text(result.path("document"),"id"))){retiredReceipts.add(rows.getString(1));continue;}
                mapSources(result);receipts.put(rows.getString(1),json.writeValueAsString(result));
            }
        }
        try(var insert=connection.prepareStatement("INSERT INTO harvest_lot_alias(legacy_id,lot_id) VALUES(?,?) ON DUPLICATE KEY UPDATE lot_id=VALUES(lot_id)")){
            for(var entry:aliases.entrySet()){insert.setString(1,entry.getKey());insert.setString(2,entry.getValue());insert.addBatch();}insert.executeBatch();
        }
        try(var statement=connection.createStatement()){statement.executeUpdate("DELETE FROM record_plot");}
        try(var insert=connection.prepareStatement("INSERT INTO record_plot(record_id,group_id,plot_id,group_name,plot_name,inputs_json,batch_id) VALUES(?,?,?,?,?,?,'')")){
            for(var a:allocations.values()){insert.setString(1,a.record());insert.setString(2,a.group());insert.setString(3,a.plot());insert.setString(4,a.groupName());insert.setString(5,a.plotName());insert.setString(6,json.writeValueAsString(a.inputs()));insert.addBatch();}insert.executeBatch();
        }
        var holds=new HashMap<String,Document>();var duplicateHolds=new HashSet<String>();
        for(var document:documents)if(document.kind().equals("hold")){
            String source=text(document.body(),"lotId");var prior=holds.get(source);
            if(prior==null)holds.put(source,document);
            else{
                if(!document.body().path("void").asBoolean()&&document.body().path("paused").asBoolean()){
                    prior.body().put("void",false);prior.body().put("paused",true);prior.body().put("reason",text(document.body(),"reason"));
                }
                duplicateHolds.add(document.id());
            }
        }
        try(var update=connection.prepareStatement("UPDATE farm_document SET body_json=?,version=version+1 WHERE id=?")){
            for(var document:documents)if(!RETIRED.contains(document.kind())&&!duplicateHolds.contains(document.id())){update.setString(1,json.writeValueAsString(document.body()));update.setString(2,document.id());update.addBatch();}update.executeBatch();
        }
        try(var update=connection.prepareStatement("UPDATE farm_command SET result_json=? WHERE id=?")){
            for(var entry:receipts.entrySet()){update.setString(1,entry.getValue());update.setString(2,entry.getKey());update.addBatch();}update.executeBatch();
        }
        try(var delete=connection.prepareStatement("DELETE FROM farm_command WHERE id=?")){
            for(String id:retiredReceipts){delete.setString(1,id);delete.addBatch();}delete.executeBatch();
        }
        try(var delete=connection.prepareStatement("DELETE FROM audit_log WHERE entity_id=?")){
            for(String id:retiredIds){delete.setString(1,id);delete.addBatch();}delete.executeBatch();
        }
        try(var delete=connection.prepareStatement("DELETE FROM farm_document WHERE id=?")){
            var remove=new HashSet<>(retiredIds);remove.addAll(duplicateHolds);for(String id:remove){delete.setString(1,id);delete.addBatch();}delete.executeBatch();
        }
        // Preserve the epoch so pending harvest and sales operations are not silently discarded.
    }
}
