package com.cloudtea.knowledgegraph;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class CompatibleEmbeddingGatewayTest {
    private HttpServer server;
    @AfterEach void stop(){if(server!=null)server.stop(0);}
    @Test void noKeyMeansUnavailableNotSyntheticVectors() {
        var gateway=new CompatibleEmbeddingGateway(true,"http://127.0.0.1:1","","test",100);
        assertThat(gateway.configured()).isFalse();assertThat(gateway.embed("知识")).isEmpty();
    }
    @Test void sendsRealProtocolAndValidatesDimension()throws Exception {
        var count=new AtomicInteger();var json=new ObjectMapper();
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/embeddings",exchange->{
            var request=json.readTree(exchange.getRequestBody().readAllBytes());
            assertThat(request.path("input").asText()).isEqualTo("测试知识");
            assertThat(request.path("dimensions").asInt()).isEqualTo(1024);
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-only-key");
            int dimensions=count.getAndIncrement()==0?1024:3;
            float[] vector=new float[dimensions];Arrays.fill(vector,0.1f);
            byte[] body=json.writeValueAsBytes(Map.of("data",List.of(Map.of("embedding",vector))));
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);
            exchange.getResponseBody().write(body);exchange.close();
        });server.start();
        var gateway=new CompatibleEmbeddingGateway(true,"http://127.0.0.1:"+server.getAddress().getPort(),"test-only-key","test-real-provider-contract",1000);
        assertThat(gateway.embed("测试知识").orElseThrow().vector()).hasSize(1024);
        assertThat(gateway.embed("测试知识")).isEmpty();assertThat(count.get()).isEqualTo(2);
    }
    @Test void rejectsZeroNonFiniteOrWrongDimensionVectors() {
        assertThatThrownBy(()->new SemanticEmbeddingGateway.Embedding("test",new float[1024])).isInstanceOf(IllegalArgumentException.class);
        var values=new float[1024];Arrays.fill(values,1);values[0]=Float.NaN;
        assertThatThrownBy(()->new SemanticEmbeddingGateway.Embedding("test",values)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SemanticEmbeddingGateway.Embedding("test",new float[]{1,2})).isInstanceOf(IllegalArgumentException.class);
    }
}
