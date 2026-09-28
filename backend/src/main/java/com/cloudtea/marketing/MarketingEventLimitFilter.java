package com.cloudtea.marketing;

import com.cloudtea.merchantworkflow.WorkflowRepository;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/** A bounded local abuse guard. A production ingress may add distributed limits across replicas. */
@Component @Order(20)
public class MarketingEventLimitFilter extends OncePerRequestFilter {
    private record Window(long minute,int count){}
    private final ConcurrentHashMap<String,Window> windows=new ConcurrentHashMap<>();
    @Override protected boolean shouldNotFilter(HttpServletRequest request){return !request.getRequestURI().equals("/api/v1/public/marketing/events")||!request.getMethod().equals("POST");}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
        long minute=Instant.now().getEpochSecond()/60;
        if(windows.size()>5000)windows.entrySet().removeIf(e->e.getValue().minute()<minute);
        if(windows.size()>10000){reject(response,429,"MARKETING_EVENT_RATE_LIMITED");return;}
        String key=WorkflowRepository.sha(request.getRemoteAddr().getBytes(StandardCharsets.UTF_8));
        Window current=windows.compute(key,(k,old)->old==null||old.minute()!=minute?new Window(minute,1):new Window(minute,Math.min(201,old.count()+1)));
        if(current.count()>200){response.setHeader("Retry-After","60");reject(response,429,"MARKETING_EVENT_RATE_LIMITED");return;}
        byte[] bytes=request.getInputStream().readNBytes(131073);
        if(bytes.length>131072){reject(response,413,"MARKETING_EVENT_TOO_LARGE");return;}
        chain.doFilter(new HttpServletRequestWrapper(request){
            @Override public ServletInputStream getInputStream(){
                var input=new ByteArrayInputStream(bytes);
                return new ServletInputStream(){
                    public int read(){return input.read();}
                    public boolean isFinished(){return input.available()==0;}
                    public boolean isReady(){return true;}
                    public void setReadListener(ReadListener listener){throw new UnsupportedOperationException("Synchronous JSON endpoint");}
                };
            }
            @Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8));}
        },response);
    }
    private void reject(HttpServletResponse response,int status,String code)throws IOException {
        response.setStatus(status);response.setContentType("application/json;charset=UTF-8");response.setHeader("Cache-Control","no-store");
        response.getWriter().write("{\"error\":{\"code\":\""+code+"\",\"message\":\"推广事件上报过多或内容过大，请稍后重试\",\"retryable\":"+(status==429)+"}}");
    }
}
