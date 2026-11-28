package cn.farm;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.*;
import org.springframework.stereotype.Component;
import static cn.farm.Domain.*;
import static cn.farm.Store.*;

/** DeepSeek's file and search extensions, kept server-side with the existing credentials. */
@Component
class AssistantProvider {
    private final AssistantModel model;
    private final Json json;
    private final HttpClient http = AssistantHttpClients.builder().build();
    AssistantProvider(AssistantModel model, Json json) { this.model=model; this.json=json; }

    HttpRequest.Builder request(String path) {
        if (model.key()==null || model.key().isBlank()) throw new Problem(503,"经营助手尚未配置 DeepSeek");
        return HttpRequest.newBuilder(URI.create("https://api.deepseek.com"+path))
                .timeout(Duration.ofSeconds(240)).header("Authorization","Bearer "+model.key());
    }

    Map<?,?> send(HttpRequest request) {
        try {
            var response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if(request.method().equals("DELETE") && (response.statusCode()==404 || response.statusCode()==204))return Map.of();
            if (response.statusCode()/100!=2) throw new Problem(502,"DeepSeek 服务请求失败（"+response.statusCode()+"）");
            return json.read(response.body(),Map.class);
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new java.util.concurrent.CancellationException(); }
        catch (IOException e) { throw new Problem(502,"无法连接 DeepSeek，请稍后重试"); }
    }

    List<?> search(String query) {
        if (query==null || query.isBlank() || query.codePointCount(0,query.length())>128)
            throw new Problem(400,"请填写 1 至 128 字的公开搜索关键词");
        // Search has neither chat history nor attachments nor database tools in its request.
        if (query.matches("(?s).*(工资|欠款|密码|令牌|工号|身份证|手机号|客户明细|工人姓名|\\d{7,}).*"))
            throw new Problem(400,"搜索关键词不能包含内部明细，请改为公开信息关键词");
        var result=send(request("/v1/tools/search").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.write(Map.of("query",query,"count",10,"need_content",false)))).build());
        if (!(result.get("results") instanceof List<?> rows)) throw new Problem(502,"搜索服务未返回有效结果");
        return rows.stream().filter(Map.class::isInstance).map(Map.class::cast).filter(r->safeUrl(Objects.toString(r.get("url"),"")))
                .map(r->Map.of("title",Objects.toString(r.get("title"),"网页"),"url",Objects.toString(r.get("url"),""),
                        "snippet",Objects.toString(r.get("snippet"),""))).toList();
    }
    static boolean safeUrl(String url) {
        try { var uri=URI.create(url); return Set.of("https","http").contains(uri.getScheme()) && uri.getHost()!=null && uri.getUserInfo()==null; }
        catch (RuntimeException e) { return false; }
    }

    String upload(String name,String type,byte[] bytes,boolean document) {
        String boundary="farm"+UUID.randomUUID().toString().replace("-","");
        try {
            var out=new ByteArrayOutputStream();
            out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\n"+
                    (document?"rich_layout_recognition":"user_data")+"\r\n--"+boundary+
                    "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""+name.replaceAll("[\"\\r\\n]","_")+"\"\r\nContent-Type: "+type+"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(bytes); out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
            var result=send(request("/files").header("Content-Type","multipart/form-data; boundary="+boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build());
            String id=Objects.toString(result.get("id"),"");
            if (!id.matches("[A-Za-z0-9_-]{1,120}")) throw new Problem(502,"附件解析结果无效");
            return id;
        } catch(IOException e) { throw new Problem(500,"附件处理失败"); }
    }

    void deleteFile(String id) { send(request("/files/"+id).DELETE().build()); }

    record Answer(Map<String,Object> message,String content,boolean truncated) {
        Answer(Map<String,Object> message,String content){this(message,content,false);}
    }
    @SuppressWarnings("unchecked")
    Answer chat(List<Map<String,Object>> messages,List<?> tools,boolean thinking,
                BiConsumer<String,String> event,Consumer<InputStream> connection,Runnable check) throws Exception {
        var payload=new LinkedHashMap<String,Object>();
        payload.put("model",model.modelName()); payload.put("messages",messages); payload.put("stream",true);
        payload.put("max_tokens",8000); payload.put("thinking",Map.of("type",thinking?"enabled":"disabled"));
        if (!tools.isEmpty()) payload.put("tools",tools);
        var request=request("/chat/completions").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.write(payload))).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
        connection.accept(response.body());
        try (var body=response.body()) {
            if (response.statusCode()/100!=2) throw new Problem(502,"DeepSeek 回复失败（"+response.statusCode()+"）");
            var text=new StringBuilder(); var reasoning=new StringBuilder();
            var calls=new TreeMap<Integer,Map<String,Object>>();
            var reader=new BufferedReader(new InputStreamReader(body,StandardCharsets.UTF_8));
            String line; boolean completed=false,truncated=false;
            while ((line=reader.readLine())!=null) {
                check.run();
                if (!line.startsWith("data:")) continue;
                String data=line.substring(5).strip();
                if (data.equals("[DONE]")) {completed=true;break;}
                var frame=json.read(data,Map.class);
                if (frame.containsKey("error")) throw new Problem(502,"DeepSeek 生成失败");
                if (!(frame.get("choices") instanceof List<?> choices) || choices.isEmpty()) continue;
                var choice=(Map<?,?>)choices.getFirst();
                if("length".equals(choice.get("finish_reason")))truncated=true;
                var delta=(Map<?,?>)choice.get("delta"); if (delta==null) continue;
                if (delta.get("content") instanceof String part) { text.append(part);event.accept("delta",part); }
                if (delta.get("reasoning_content") instanceof String part) { reasoning.append(part);event.accept("thinking",part); }
                if (text.length()>100000 || reasoning.length()>100000) throw new Problem(502,"回复过长，请缩小提问范围");
                if (delta.get("tool_calls") instanceof List<?> chunks) for(var item:chunks) {
                    var chunk=(Map<String,Object>)item; int index=((Number)chunk.get("index")).intValue();
                    var call=calls.computeIfAbsent(index,n->new LinkedHashMap<>(Map.of("type","function","id","","function",new LinkedHashMap<>(Map.of("name","","arguments","")))));
                    if(chunk.get("id") instanceof String v) call.put("id",v);
                    if(chunk.get("function") instanceof Map<?,?> f) {
                        var function=(Map<String,Object>)call.get("function");
                        for(String key:List.of("name","arguments")) if(f.get(key) instanceof String v) function.put(key,function.get(key)+v);
                    }
                }
            }
            check.run();
            if (!completed) throw new Problem(502,"回复连接中断，请重新生成");
            var answer=new LinkedHashMap<String,Object>(); answer.put("role","assistant");answer.put("content",text.toString());
            if(thinking) answer.put("reasoning_content",reasoning.toString());
            if(!calls.isEmpty()) answer.put("tool_calls",List.copyOf(calls.values()));
            return new Answer(answer,text.toString(),truncated);
        }
    }
}
