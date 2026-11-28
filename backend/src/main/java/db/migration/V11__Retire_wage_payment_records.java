package db.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V11__Retire_wage_payment_records extends BaseJavaMigration {
    @Override public void migrate(Context context) throws Exception {
        Connection connection=context.getConnection();
        var mapper=new ObjectMapper();
        try(var statement=connection.createStatement();
            var rows=statement.executeQuery("SELECT id,after_json FROM audit_log WHERE action IN ('SETTLE','SUPPLEMENT')");
            var update=connection.prepareStatement("UPDATE audit_log SET after_json=? WHERE id=?")){
            while(rows.next()){
                if(!(mapper.readTree(rows.getString(2)) instanceof ObjectNode snapshot))continue;
                boolean changed=snapshot.remove("payments")!=null;
                for(var row:snapshot.path("workers"))if(row instanceof ObjectNode worker){
                    changed|=worker.remove("paid")!=null;
                    changed|=worker.remove("unpaid")!=null;
                }
                if(!changed)continue;
                update.setString(1,mapper.writeValueAsString(snapshot));
                update.setString(2,rows.getString(1));
                update.addBatch();
            }
            update.executeBatch();
        }
        try(var statement=connection.createStatement()){
            statement.executeUpdate("DELETE FROM audit_log WHERE action='PAYMENT'");
            statement.executeUpdate("DELETE FROM payment");
        }
    }
}
