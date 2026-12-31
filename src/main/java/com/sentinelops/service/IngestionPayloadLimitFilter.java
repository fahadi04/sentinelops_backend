package com.sentinelops.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.common.ApiError;
import com.sentinelops.common.CorrelationIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class IngestionPayloadLimitFilter extends OncePerRequestFilter {
    private static final int MAX_BYTES = 262_144;
    private final ObjectMapper mapper;
    public IngestionPayloadLimitFilter(ObjectMapper mapper) { this.mapper=mapper; }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) { return !"/api/v1/events/ingest".equals(request.getRequestURI()) || !"POST".equals(request.getMethod()); }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        byte[] body=request.getInputStream().readNBytes(MAX_BYTES+1);
        if(body.length>MAX_BYTES) {
            Object id=request.getAttribute(CorrelationIdFilter.ATTRIBUTE); String correlation=id==null?"unavailable":id.toString();
            response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());response.setContentType("application/json");response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            mapper.writeValue(response.getOutputStream(),new ApiError(Instant.now(),413,"PAYLOAD_TOO_LARGE","Event payload exceeds 256 KiB",Map.of(),request.getRequestURI(),correlation));return;
        }
        HttpServletRequestWrapper wrapped=new HttpServletRequestWrapper(request) {
            @Override public ServletInputStream getInputStream() { ByteArrayInputStream input=new ByteArrayInputStream(body); return new ServletInputStream() {
                @Override public int read(){return input.read();}
                @Override public boolean isFinished(){return input.available()==0;}
                @Override public boolean isReady(){return true;}
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Async ingestion is not supported"); }
            }; }
            @Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),getCharacterEncoding()==null?StandardCharsets.UTF_8:java.nio.charset.Charset.forName(getCharacterEncoding())));}
            @Override public int getContentLength(){return body.length;}
            @Override public long getContentLengthLong(){return body.length;}
        };
        chain.doFilter(wrapped,response);
    }
}
