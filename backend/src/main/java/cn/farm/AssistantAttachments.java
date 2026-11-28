package cn.farm;

import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import static cn.farm.Domain.*;
import static cn.farm.Store.*;

@Service
class AssistantAttachments {
    private final Store db;
    private final AssistantHistory history;
    private final AssistantProvider provider;
    private final ScheduledExecutorService cleaner=Executors.newSingleThreadScheduledExecutor();
    AssistantAttachments(Store db,AssistantHistory history,AssistantProvider provider) {
        this.db=db;this.history=history;this.provider=provider;
        cleaner.scheduleWithFixedDelay(this::cleanup,60,60,TimeUnit.SECONDS);
    }
    record FileData(String id,String name,String mediaType,byte[] bytes,String providerId) {}
    record Kind(String mediaType,boolean document) {}

    static Kind validate(String name,byte[] bytes) {
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        boolean small=Set.of("xls","xlsx","csv").contains(ext);
        if(bytes.length==0 || bytes.length>(small?32L:64L)*1024*1024) throw new Problem(400,"附件为空或超过大小限制");
        String head=new String(bytes,0,Math.min(bytes.length,16),StandardCharsets.ISO_8859_1);
        String type=switch(ext) {
            case "png" -> head.startsWith("\u0089PNG\r\n\u001a\n")?"image/png":"";
            case "jpg","jpeg" -> bytes.length>3 && (bytes[0]&255)==255 && (bytes[1]&255)==216 && (bytes[2]&255)==255?"image/jpeg":"";
            case "gif" -> head.startsWith("GIF87a")||head.startsWith("GIF89a")?"image/gif":"";
            case "webp" -> head.startsWith("RIFF")&&head.substring(8).startsWith("WEBP")?"image/webp":"";
            case "pdf" -> head.startsWith("%PDF-")?"application/pdf":"";
            case "docx","xlsx" -> zipHas(bytes,ext.equals("docx")?"word/document.xml":"xl/workbook.xml")?
                    (ext.equals("docx")?"application/vnd.openxmlformats-officedocument.wordprocessingml.document":"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"):"";
            case "doc","xls" -> oleHas(bytes,ext.equals("doc")?"WordDocument":"Workbook")?
                    (ext.equals("doc")?"application/msword":"application/vnd.ms-excel"):"";
            case "csv" -> validText(bytes)?"text/csv":"";
            default -> "";
        };
        if(type.isEmpty()) throw new Problem(400,"附件格式不支持或与文件内容不符");
        return new Kind(type,Set.of("pdf","doc","docx").contains(ext));
    }
    private static boolean zipHas(byte[] bytes,String entry) {
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry item; int count=0;long expanded=0;byte[] buffer=new byte[8192];boolean found=false;
            while((item=zip.getNextEntry())!=null) {
                if(++count>10000)return false;
                if(item.getName().equals(entry))found=true;
                int n;while((n=zip.read(buffer))!=-1) { expanded+=n;if(expanded>128L*1024*1024)return false; }
            }
            return found;
        }catch(IOException e){return false;}
    }
    private static boolean oleHas(byte[] bytes,String entry) {
        try(var fs=new POIFSFileSystem(new ByteArrayInputStream(bytes))){return fs.getRoot().hasEntry(entry) || entry.equals("Workbook")&&fs.getRoot().hasEntry("Book");}
        catch(Exception e){return false;}
    }
    private static boolean validText(byte[] bytes) {
        try { String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();return text.indexOf('\0')<0; }
        catch(CharacterCodingException e){return false;}
    }
    Map<String,Object> upload(Actor actor,String conversation,MultipartFile file) {
        history.owned(actor,conversation);
        String name=Objects.toString(file.getOriginalFilename(),"附件").replace('\\','/');
        name=name.substring(name.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}]","");
        if(name.isBlank()||name.length()>255)throw new Problem(400,"附件名称无效");
        try {
            byte[] bytes=file.getBytes(); Kind kind=validate(name,bytes);String attachment=id();
            String finalName=name;
            db.tx.executeWithoutResult(tx->{
                db.one("SELECT id FROM assistant_conversation WHERE id=? FOR UPDATE",conversation);
                history.owned(actor,conversation);
                int count=db.jdbc.queryForObject("SELECT COUNT(*) FROM assistant_attachment WHERE conversation_id=? AND turn_id IS NULL",Integer.class,conversation);
                if(count>=50)throw new Problem(400,"每条消息最多添加 50 个附件");
                db.jdbc.update("INSERT INTO assistant_attachment(id,conversation_id,name,media_type,byte_size,original) VALUES(?,?,?,?,?,?)",attachment,conversation,finalName,kind.mediaType(),bytes.length,new byte[0]);
                for(int offset=0,chunk=0;offset<bytes.length;offset+=1024*1024,chunk++)
                    db.jdbc.update("INSERT INTO assistant_attachment_chunk(attachment_id,chunk_number,data) VALUES(?,?,?)",attachment,chunk,Arrays.copyOfRange(bytes,offset,Math.min(bytes.length,offset+1024*1024)));
            });
            String remote=null;
            try {
                remote=provider.upload(name,kind.mediaType(),bytes,kind.document());
                if(db.jdbc.update("UPDATE assistant_attachment SET provider_id=? WHERE id=?",remote,attachment)==0) {
                    queue(remote);throw new Problem(409,"会话或附件已删除");
                }
                history.owned(actor,conversation);
                return metadata(attachment);
            } catch(RuntimeException e) {
                db.jdbc.update("DELETE FROM assistant_attachment WHERE id=?",attachment);
                if(remote!=null)queue(remote);
                throw e;
            }
        }catch(IOException e){throw new Problem(400,"无法读取附件");}
    }
    Map<String,Object> metadata(String id) {return db.one("SELECT id,name,media_type,byte_size FROM assistant_attachment WHERE id=?",id);}
    FileData file(Actor actor,String conversation,String id) {
        history.owned(actor,conversation);
        var rows=db.jdbc.query("SELECT id,name,media_type,original,provider_id FROM assistant_attachment WHERE id=? AND conversation_id=?",
                (r,n)->new FileData(r.getString(1),r.getString(2),r.getString(3),r.getBytes(4),r.getString(5)),id,conversation);
        if(rows.isEmpty())throw new Problem(404,"附件不存在");
        var item=rows.getFirst();var chunks=db.jdbc.query("SELECT data FROM assistant_attachment_chunk WHERE attachment_id=? ORDER BY chunk_number",(r,n)->r.getBytes(1),id);
        if(chunks.isEmpty())return item;
        var output=new ByteArrayOutputStream();for(byte[] chunk:chunks)output.writeBytes(chunk);
        return new FileData(item.id(),item.name(),item.mediaType(),output.toByteArray(),item.providerId());
    }
    List<Map<String,Object>> content(Actor actor,String conversation,Object attachments) {
        history.owned(actor,conversation);
        var result=new ArrayList<Map<String,Object>>();
        if(attachments instanceof List<?> files)for(var item:files) {
            String id=str((Map<String,Object>)item,"id");
            var file=db.one("SELECT provider_id FROM assistant_attachment WHERE id=? AND conversation_id=?",id,conversation);
            String remote=str(file,"provider_id");if(remote.isEmpty())throw new Problem(409,"附件仍在处理中");
            result.add(Map.of("type","file","file_id",remote));
        }
        return result;
    }
    void remove(Actor actor,String conversation,String id) {
        history.owned(actor,conversation);
        db.tx.executeWithoutResult(tx->{
            var row=db.one("SELECT provider_id,turn_id FROM assistant_attachment WHERE id=? AND conversation_id=? FOR UPDATE",id,conversation);
            if(!str(row,"turn_id").isEmpty())throw new Problem(409,"已发送附件随会话保留，请删除会话");
            queue(str(row,"provider_id"));db.jdbc.update("DELETE FROM assistant_attachment WHERE id=?",id);
        });
    }
    void deleteConversation(Actor actor,String conversation) {
        db.tx.executeWithoutResult(tx->{
            history.owned(actor,conversation);
            db.one("SELECT id FROM assistant_conversation WHERE id=? FOR UPDATE",conversation);
            for(var row:db.rows("SELECT provider_id FROM assistant_attachment WHERE conversation_id=?",conversation))queue(str(row,"provider_id"));
            history.delete(actor,conversation);
        });
    }
    void queue(String remote) {
        if(remote==null||remote.isBlank())return;
        try{db.jdbc.update("INSERT INTO assistant_file_cleanup(provider_id) VALUES(?)",remote);}catch(org.springframework.dao.DuplicateKeyException ignored){}
    }
    void cleanup() {
        try {
            // Only abandoned, unsent uploads expire; conversations and sent files never expire automatically.
            for(var row:db.rows("SELECT id,provider_id FROM assistant_attachment WHERE turn_id IS NULL AND created_at < ?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(86400)))) {
                queue(str(row,"provider_id")); db.jdbc.update("DELETE FROM assistant_attachment WHERE id=? AND turn_id IS NULL",str(row,"id"));
            }
            for(var row:db.rows("SELECT provider_id FROM assistant_file_cleanup ORDER BY created_at LIMIT 20")) {
                String remote=str(row,"provider_id");
                // A regenerated branch may still reference the same remote file.
                if(db.exists("SELECT 1 FROM assistant_attachment WHERE provider_id=?",remote))continue;
                try{provider.deleteFile(remote);db.jdbc.update("DELETE FROM assistant_file_cleanup WHERE provider_id=?",remote);}
                catch(RuntimeException e){db.jdbc.update("UPDATE assistant_file_cleanup SET attempts=attempts+1 WHERE provider_id=?",remote);}
            }
        }catch(RuntimeException ignored){/* Queue survives a restart or a temporary database outage. */}
    }
    @PreDestroy void close(){cleaner.shutdownNow();}
}
