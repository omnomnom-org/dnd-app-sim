package org.omnomnom.dnd.sim.adapter.in.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request body above {@link #LIMIT} bytes with {@code 413 payload-too-large}, before anything reads it as JSON. A
 * body whose length the request states is judged by that. One sent in chunks is read here, one byte past the limit at
 * most, and then handed on.
 */
public final class BodyLimitFilter extends OncePerRequestFilter {

    /** The largest body accepted, in bytes. */
    static final int LIMIT = 64 * 1024;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long stated = request.getContentLengthLong();
        if (stated > LIMIT) {
            tooLarge(response);
        } else if (stated >= 0) {
            chain.doFilter(request, response);
        } else {
            byte[] body = request.getInputStream().readNBytes(LIMIT + 1);
            if (body.length > LIMIT) {
                tooLarge(response);
            } else {
                chain.doFilter(new Buffered(request, body), response);
            }
        }
    }

    private static void tooLarge(HttpServletResponse response) throws IOException {
        AccessFilter.problem(response, 413, "payload-too-large", "Payload too large",
                "The request body is larger than " + LIMIT + " bytes.");
    }

    /** The request with the body that was read from it. */
    private static final class Buffered extends HttpServletRequestWrapper {

        private final ServletInputStream stream;

        Buffered(HttpServletRequest request, byte[] body) {
            super(request);
            this.stream = new Bytes(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return stream;
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    /** Bytes already in memory, read the blocking way. */
    private static final class Bytes extends ServletInputStream {

        private final ByteArrayInputStream in;

        Bytes(byte[] body) {
            super();
            this.in = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return in.read();
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            return in.read(target, offset, length);
        }

        @Override
        public boolean isFinished() {
            return in.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException("the body is in memory and is read without waiting");
        }
    }
}
