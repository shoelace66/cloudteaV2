package com.cloudtea.integration.asr;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class MultipartAsrGatewayTest {
    @Test void providerReceivesFixedLengthMultipartAndUnchangedBinaryAudio() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var body=new AtomicReference<byte[]>();var length=new AtomicReference<String>();var type=new AtomicReference<String>();
        server.createContext("/v1/audio/transcriptions",exchange->{
            length.set(exchange.getRequestHeaders().getFirst("Content-Length"));type.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(exchange.getRequestBody().readAllBytes());
            boolean accepted=length.get()!=null&&exchange.getRequestHeaders().getFirst("Transfer-Encoding")==null;
            byte[] json="{\"text\":\"请推荐红茶\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");exchange.getResponseHeaders().add("x-siliconcloud-trace-id","provider-trace-123");
            exchange.sendResponseHeaders(accepted?200:400,json.length);exchange.getResponseBody().write(json);exchange.close();
        });server.start();
        try {
            byte[] audio={0,1,2,(byte)255,13,10,0};
            var result=new MultipartAsrGateway().transcribe("http://127.0.0.1:"+server.getAddress().getPort()+"/v1","Qwen/Qwen3-ASR-1.7B","test-key",audio,"audio/mp3","voice.mp3");
            assertThat(result.transcript()).isEqualTo("请推荐红茶");assertThat(result.requestId()).isEqualTo("provider-trace-123");
            assertThat(Integer.parseInt(length.get())).isEqualTo(body.get().length);assertThat(type.get()).startsWith("multipart/form-data;boundary=");
            String raw=new String(body.get(),StandardCharsets.ISO_8859_1);
            assertThat(raw).contains("Qwen/Qwen3-ASR-1.7B","name=\"file\"; filename=\"voice.mp3\"","audio/mpeg",new String(audio,StandardCharsets.ISO_8859_1));
        } finally {server.stop(0);}
    }
}
