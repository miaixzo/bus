/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.starter.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.WebUtils;

import org.miaixz.bus.auth.guard.ForwardDecision;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.SignValidator;
import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.RelevantException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.crypto.Builder;
import org.miaixz.bus.spring.web.wrapper.CachedBodyRequestWrapper;

/**
 * Applies the common service identity decision at the Servlet boundary.
 * <p>
 * Admitted requests expose any verified identity through {@link InboundDecision#ATTRIBUTE}. When the protected route
 * requires a forward decision, the filter consumes it before exposing the verified business context.
 *
 * @author Kimi Liu
 */
public class ServiceGuardFilter extends OncePerRequestFilter {

    /**
     * Identity component shared with the outbound adapter.
     */
    private final GuardEvaluator identity;

    /**
     * Requires an enrolled decision for every request outside the configured identity-only routes.
     */
    private final boolean verifiedProjectionOnly;

    /**
     * Exact deployment-enrolled operation and payload coordinates.
     */
    private final Map<ProofRoute, ProofPayload> routes;

    /**
     * Exact routes where the deployment requires service identity without a business proof.
     */
    private final Set<ProofRoute> identityOnlyRoutes;

    /**
     * Configured business decision verifier, unavailable until deployment settings are complete.
     */
    private final ForwardDecision.Verifier forwardVerifier;

    /**
     * Bound for business proof requests that carry a JSON body.
     */
    private final long proofBodyLimit;

    /**
     * Creates the Servlet service identity filter.
     *
     * @param identity shared service identity evaluator
     */
    public ServiceGuardFilter(GuardEvaluator identity) {
        this(identity, false, Map.of(), Set.of(), null, SignValidator.FORWARD_BODY_LIMIT);
    }

    /**
     * Creates the Servlet gate with its deployment-owned business proof boundary.
     *
     * @param identity               shared service identity evaluator
     * @param verifiedProjectionOnly whether business proof is mandatory outside the identity-only routes
     * @param routes                 exact application-relative methods and paths enrolled for business proof
     * @param identityOnlyRoutes     exact methods and paths exempt from business proof
     * @param forwardVerifier        configured verifier, or null while deployment settings are unavailable
     * @param proofBodyLimit         maximum cached JSON bytes
     */
    ServiceGuardFilter(GuardEvaluator identity, boolean verifiedProjectionOnly, Map<ProofRoute, ProofPayload> routes,
            Set<ProofRoute> identityOnlyRoutes, ForwardDecision.Verifier forwardVerifier, long proofBodyLimit) {
        this.identity = identity;
        this.verifiedProjectionOnly = verifiedProjectionOnly;
        this.routes = Map.copyOf(routes);
        this.identityOnlyRoutes = Set.copyOf(identityOnlyRoutes);
        this.forwardVerifier = forwardVerifier;
        this.proofBodyLimit = proofBodyLimit;
    }

    /**
     * Evaluates service identity once and caches the original body when needed for forward proof verification.
     *
     * @param request  current Servlet request
     * @param response current Servlet response
     * @param chain    remaining filter chain
     * @throws ServletException if downstream request processing fails
     * @throws IOException      if reading the request or writing the response fails
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (verifiedProjectionOnly) {
            request.removeAttribute(ForwardDecision.ATTRIBUTE);
        }
        String path = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements().stream()
                .map(part -> part instanceof PathSegment segment ? segment.valueToMatch() : part.value())
                .collect(Collectors.joining());
        var decision = identity.acceptHeaders(path, null, name -> Collections.list(request.getHeaders(name)));
        int status = switch (decision.status()) {
            case ACCEPTED -> Http.Status.OK;
            case REJECTED -> Http.Status.UNAUTHORIZED;
            case FORBIDDEN -> Http.Status.FORBIDDEN;
            case UNAVAILABLE -> Http.Status.SERVICE_UNAVAILABLE;
        };
        if (status != Http.Status.OK) {
            reject(response, status);
            return;
        }

        HttpServletRequest admitted = request;
        try {
            if (verifiedProjectionOnly) {
                admitted = verifyForward(request, decision);
            } else if (needsNativeProofBody(request)) {
                admitted = cacheBody(request, SignValidator.FORWARD_BODY_LIMIT);
            }
        } catch (ForwardDecision.Rejected rejected) {
            reject(
                    response,
                    rejected.status() == ForwardDecision.Status.UNAVAILABLE ? Http.Status.SERVICE_UNAVAILABLE
                            : Http.Status.FORBIDDEN);
            return;
        } catch (ResponseStatusException rejected) {
            reject(response, rejected.getStatusCode().value());
            return;
        }
        request.setAttribute(InboundDecision.ATTRIBUTE, decision);
        chain.doFilter(new HttpServletRequestWrapper(admitted) {

            /**
             * Returns a visible request header.
             *
             * @param name requested header
             * @return value or null when the header is reserved for service identity
             */
            @Override
            public String getHeader(String name) {
                return hiddenHeader(name) ? null : super.getHeader(name);
            }

            /**
             * Returns all visible values of a request header.
             *
             * @param name requested header
             * @return values with service identity credentials omitted
             */
            @Override
            public Enumeration<String> getHeaders(String name) {
                return hiddenHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }

            /**
             * Returns visible header names.
             *
             * @return header names excluding those reserved for service identity
             */
            @Override
            public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(
                        Collections.list(super.getHeaderNames()).stream().filter(name -> !hiddenHeader(name)).toList());
            }

        }, response);
    }

    /**
     * Verifies and consumes the decision for one protected business operation.
     *
     * @param request authenticated request carrying its unchanged wire coordinates
     * @param inbound service identity result
     * @return request with any verified body available to MVC
     */
    private HttpServletRequest verifyForward(HttpServletRequest request, InboundDecision inbound) {
        String method = request.getMethod();
        String context = request.getContextPath();
        String rawPath = request.getRequestURI();
        if (!rawPath.startsWith(context + Symbol.SLASH)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var coordinate = new ProofRoute(method, rawPath.substring(context.length()));
        ProofPayload payload = routes.get(coordinate);
        if (payload == null && identityOnlyRoutes.contains(coordinate)) {
            return request;
        }
        if (inbound.verified() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (forwardVerifier == null || payload == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (Collections.list(request.getHeaders(Http.Header.CONTENT_TYPE)).size() > Normal._1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        ForwardDecision.RequestRoute route;
        try {
            route = ForwardDecision.RequestRoute
                    .of(method, rawPath, context, request.getQueryString(), request.getContentType(), payload.kind());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var body = new ProofBody(request, payload, proofBodyLimit);
        var verified = forwardVerifier.verify(inbound, name -> Collections.list(request.getHeaders(name)), route, body);
        request.setAttribute(ForwardDecision.ATTRIBUTE, verified);
        return body.request;
    }

    /**
     * Identifies header material that is private to the service authentication boundary.
     *
     * @param name header being read
     * @return whether this filter removes the header from the admitted request
     */
    private boolean hiddenHeader(String name) {
        return identity.reservesHeader(null, name)
                || verifiedProjectionOnly && Http.Auth.FORWARD_PROOF_HEADER.equalsIgnoreCase(name);
    }

    /**
     * Detects existing native proofs that require preservation of their original JSON bytes.
     *
     * @param request incoming request
     * @return whether the existing native proof reader needs a cached body
     */
    private static boolean needsNativeProofBody(HttpServletRequest request) {
        String method = request.getMethod();
        boolean read = Http.Method.GET.matches(method) || Http.Method.HEAD.matches(method);
        boolean hasBody = request.getContentLengthLong() > 0 || request.getHeader(Http.Header.TRANSFER_ENCODING) != null
                || !read && request.getContentLengthLong() < 0 && request.getContentType() != null;
        return isJson(request.getContentType()) && (!read || hasBody)
                && request.getHeader(Http.Auth.FORWARD_PROOF_HEADER) != null;
    }

    /**
     * Reuses any existing cache while applying the proof-specific size bound.
     *
     * @param request active Servlet request, possibly wrapped
     * @param limit   maximum cached body size
     * @return request that exposes the same bytes repeatedly
     * @throws IOException if the request cannot be read
     */
    private static HttpServletRequest cacheBody(HttpServletRequest request, long limit) throws IOException {
        if (request.getContentLengthLong() > limit) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
        }
        CachedBodyRequestWrapper existing = WebUtils.getNativeRequest(request, CachedBodyRequestWrapper.class);
        try {
            if (existing == null) {
                return new CachedBodyRequestWrapper(request, limit);
            }
            if (existing.getBody().length > limit) {
                throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
            }
            return request;
        } catch (RelevantException oversized) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
        }
    }

    /**
     * Selects a payload contract using the deployed HTTP method and exact application-relative path.
     *
     * @param method enrolled HTTP method
     * @param path   enrolled application-relative path
     */
    record ProofRoute(String method, String path) {
    }

    /**
     * Locally declared payload and the optional names of its two multipart fields.
     *
     * @param kind     signed payload contract
     * @param textPart expected name of the text field
     * @param filePart expected name of the file field
     */
    record ProofPayload(ForwardDecision.Payload kind, String textPart, String filePart) {
    }

    /**
     * Reads the payload only after the signature and request coordinates have been checked.
     */
    private static final class ProofBody implements SupplierX<String> {

        /**
         * Request passed to MVC after successful decision consumption.
         */
        private HttpServletRequest request;

        /**
         * Payload contract enrolled for the operation.
         */
        private final ProofPayload payload;

        /**
         * Maximum number of bytes retained by the JSON wrapper.
         */
        private final long limit;

        /**
         * Creates a lazy body reader for an enrolled request.
         *
         * @param request request with unchanged content
         * @param payload deployed payload contract
         * @param limit   maximum cached JSON body size
         */
        private ProofBody(HttpServletRequest request, ProofPayload payload, long limit) {
            this.request = request;
            this.payload = payload;
            this.limit = limit;
        }

        /**
         * Returns the digest of the body that will be available to the application.
         *
         * @return SHA-256 digest of the enrolled payload
         */
        @Override
        public String getting() {
            try {
                if (payload.kind() == ForwardDecision.Payload.MULTIPART_PARTS_V1) {
                    return multipartDigest(request, payload.textPart(), payload.filePart());
                }
                boolean read = Http.Method.GET.matches(request.getMethod());
                request = cacheBody(request, read ? Normal._1 : limit);
                byte[] bytes = WebUtils.getNativeRequest(request, CachedBodyRequestWrapper.class).getBody();
                if (read != (bytes.length == 0)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
                return ForwardDecision.digest(bytes);
            } catch (IOException | ServletException | IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }

        /**
         * Checks the container-parsed multipart parts without consuming the request's input stream independently.
         *
         * @param request  authenticated multipart request
         * @param textPart expected name of the text field
         * @param filePart expected name of the file field
         * @return digest of the two declared import parts
         * @throws IOException      if a part cannot be read
         * @throws ServletException if the container rejects the multipart request
         */
        private static String multipartDigest(HttpServletRequest request, String textPart, String filePart)
                throws IOException, ServletException {
            ForwardDecision.Part text = null;
            ForwardDecision.Part file = null;
            try {
                for (Part part : request.getParts()) {
                    String name = part.getName();
                    String filename = part.getSubmittedFileName();
                    if (textPart.equals(name) && text == null && filename == null) {
                        text = partDigest(part);
                    } else if (filePart.equals(name) && file == null && filename != null) {
                        file = partDigest(part);
                    } else {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    }
                }
            } catch (IllegalStateException tooLarge) {
                throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
            }
            if (text == null || file == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            return ForwardDecision.multipartDigest(List.of(text, file));
        }

        /**
         * Hashes one container-managed multipart part without buffering the uploaded file in memory.
         *
         * @param part container-managed multipart part
         * @return the corresponding signed part descriptor
         * @throws IOException if the part cannot be read
         */
        private static ForwardDecision.Part partDigest(Part part) throws IOException {
            String filename = part.getSubmittedFileName();
            try (var input = part.getInputStream()) {
                return new ForwardDecision.Part(part.getName(), filename != null, filename, part.getContentType(),
                        part.getSize(), Builder.sha256Hex(input));
            }
        }

    }

    /**
     * Recognizes the {@code application/json} media type with optional parameters.
     *
     * @param contentType request content type, possibly {@code null}
     * @return whether the content type is valid and has the JSON type and subtype
     */
    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return org.springframework.http.MediaType.APPLICATION_JSON
                    .equalsTypeAndSubtype(org.springframework.http.MediaType.parseMediaType(contentType));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * Writes the rejection status as an uncached JSON response.
     *
     * @param response current Servlet response
     * @param status   HTTP status code to send
     * @throws IOException if the response body cannot be written
     */
    private static void reject(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setHeader(Http.Header.CACHE_CONTROL, Http.Cache.NO_STORE);
        response.setContentType(MediaType.APPLICATION_JSON);
        response.getWriter().write("{\"code\":\"" + status + "\"}");
    }

}
