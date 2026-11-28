package cn.farm;

import java.io.IOException;
import java.net.*;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;

/** Match the host's outbound proxy without changing JVM-wide networking or local business requests. */
final class AssistantHttpClients {
    private AssistantHttpClients() {}
    static HttpClient.Builder builder() { return builder(System.getenv()); }
    static HttpClient.Builder builder(Map<String,String> environment) {
        var builder=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15));
        ProxySelector proxy=proxy(environment);if(proxy!=null)builder.proxy(proxy);return builder;
    }
    static ProxySelector proxy(Map<String,String> environment) {
        String configured="";
        for(String key:List.of("DEEPSEEK_PROXY_URL","HTTPS_PROXY","https_proxy","HTTP_PROXY","http_proxy")) {
            String value=environment.getOrDefault(key,"").strip();if(!value.isEmpty()){configured=value;break;}
        }
        if(configured.isEmpty())return ProxySelector.getDefault();
        URI proxy;
        try{proxy=URI.create(configured.contains("://")?configured:"http://"+configured);}
        catch(RuntimeException e){throw new IllegalArgumentException("经营助手 HTTP 代理配置无效");}
        if(!"http".equalsIgnoreCase(proxy.getScheme())||proxy.getHost()==null||proxy.getUserInfo()!=null)
            throw new IllegalArgumentException("经营助手需要不含登录凭证的 HTTP 代理地址");
        int port=proxy.getPort()==-1?80:proxy.getPort();
        if(port<1||port>65535)throw new IllegalArgumentException("经营助手 HTTP 代理端口无效");
        var address=InetSocketAddress.createUnresolved(proxy.getHost(),port);
        String exclusions=environment.getOrDefault("NO_PROXY",environment.getOrDefault("no_proxy",""));
        return new ProxySelector(){
            @Override public List<Proxy> select(URI uri) {
                String host=Objects.toString(uri.getHost(),"").toLowerCase(Locale.ROOT);
                if(Set.of("localhost","127.0.0.1","::1","[::1]").contains(host)||host.endsWith(".localhost"))return List.of(Proxy.NO_PROXY);
                for(String entry:exclusions.split(",")) {
                    String item=entry.strip().toLowerCase(Locale.ROOT);if(item.isEmpty())continue;
                    if(item.equals("*"))return List.of(Proxy.NO_PROXY);
                    if(item.startsWith("."))item=item.substring(1);
                    int colon=item.lastIndexOf(':');
                    if(colon>0&&item.indexOf(':')==colon) {
                        String suffix=item.substring(colon+1);
                        int targetPort=uri.getPort()==-1?("https".equalsIgnoreCase(uri.getScheme())?443:80):uri.getPort();
                        if(!suffix.equals(String.valueOf(targetPort)))continue;
                        item=item.substring(0,colon);
                    }
                    if(host.equals(item)||host.endsWith("."+item))return List.of(Proxy.NO_PROXY);
                }
                return List.of(new Proxy(Proxy.Type.HTTP,address));
            }
            @Override public void connectFailed(URI uri,SocketAddress socket,IOException error) { /* Caller presents a credential-free error. */ }
        };
    }
}
