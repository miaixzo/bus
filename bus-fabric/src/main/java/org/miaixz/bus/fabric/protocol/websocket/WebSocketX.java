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
package org.miaixz.bus.fabric.protocol.websocket;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;

import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ProtocolException;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.fabric.*;
import org.miaixz.bus.fabric.guard.GuardRule;
import org.miaixz.bus.fabric.network.proxy.ProxyPlan;
import org.miaixz.bus.fabric.observe.EventObserver;
import org.miaixz.bus.fabric.protocol.Demuxer;
import org.miaixz.bus.fabric.protocol.Itinerary;
import org.miaixz.bus.fabric.protocol.Mediator;
import org.miaixz.bus.fabric.protocol.Mediator.Type;
import org.miaixz.bus.fabric.protocol.websocket.calls.WebSocketCall;

/**
 * Immutable WebSocket exchange.
 *
 * @author Kimi Liu
 */
public class WebSocketX {

    /**
     * Immutable execution specification.
     */
    private final WebSocketSpec spec;

    /**
     * Execution runner.
     */
    private final WebSocketRunner runner;

    /**
     * Callback managed by the shared call lifecycle.
     */
    private final Callback<WebSocketSession> callback;

    /**
     * Creates an exchange.
     *
     * @param builder configuration source used to create the immutable exchange specification
     */
    public WebSocketX(final Builder builder) {
        final Context current = require(builder.context, "Context");
        final EventObserver currentObserver = builder.observer == null ? EventObserver.noop() : builder.observer;
        this.spec = new WebSocketSpec(current, builder.uri, Address.from(builder.uri), builder.headers.build(),
                builder.timeout, builder.proxy, builder.guard, builder.filter, currentObserver,
                builder.demuxer == null ? builder.handler : builder.demuxer.build(), builder.listener);
        this.runner = new WebSocketRunner(spec);
        this.callback = builder.callback;
    }

    /**
     * Returns address.
     *
     * @return immutable WebSocket target address
     */
    public Address address() {
        return spec.address();
    }

    /**
     * Creates a WebSocket builder.
     *
     * @param context shared context
     * @return new WebSocket exchange builder bound to the context
     */
    public static Builder builder(final Context context) {
        return new Builder(require(context, "Context"));
    }

    /**
     * Creates a single-use call for this exchange.
     *
     * @return WebSocket call
     */
    public Call<WebSocketSession> call() {
        return WebSocketCall.create(
                spec.context().reactor().dispatcher(),
                callback,
                spec.observer(),
                spec.timeout(),
                cancellation -> Mediator.execute(Type.WEBSOCKET, cancellation, runner::open),
                dispatchKey());
    }

    /**
     * Connects this exchange synchronously.
     *
     * @return opened session
     */
    public WebSocketSession connect() {
        return execute();
    }

    /**
     * Builds a stable dispatch key for asynchronous opens.
     *
     * @return dispatch key
     */
    public String dispatchKey() {
        return runner.dispatchKey();
    }

    /**
     * Enqueues the WebSocket asynchronously.
     *
     * @return enqueued call for this WebSocket exchange
     */
    public Call<WebSocketSession> enqueue() {
        return call().enqueue();
    }

    /**
     * Executes this exchange synchronously.
     *
     * @return opened session
     */
    public WebSocketSession execute() {
        return open();
    }

    /**
     * Returns headers.
     *
     * @return immutable HTTP upgrade request headers
     */
    public Headers headers() {
        return spec.headers();
    }

    /**
     * Returns WebSocket execution path.
     *
     * @return execution itinerary containing the WebSocket protocol and target address
     */
    public Itinerary itinerary() {
        return Itinerary.of(protocol(), address());
    }

    /**
     * Creates a protocol-neutral message from this WebSocket exchange and payload.
     *
     * @param payload payload to attach to the protocol-neutral message
     * @return message representing this exchange and the supplied payload
     */
    public Message message(final Payload payload) {
        return Message.of(protocol(), address(), headers(), payload, null);
    }

    /**
     * Opens the WebSocket synchronously.
     *
     * @return opened session
     */
    public WebSocketSession open() {
        return call().execute();
    }

    /**
     * Returns the WebSocket protocol.
     *
     * @return WS or WSS protocol derived from the target address
     */
    public Protocol protocol() {
        return spec.address().protocol();
    }

    /**
     * Returns timeout policy.
     *
     * @return timeout policy captured by this exchange
     */
    public Timeout timeout() {
        return spec.timeout();
    }

    /**
     * Parses a target URI.
     *
     * @param value raw WebSocket target URL
     * @return validated WS or WSS target URI
     */
    private static URI parseTarget(final String value) {
        if (StringKit.isBlank(value) || StringKit.containsAny(value, Symbol.C_CR, Symbol.C_LF)) {
            throw new ValidateException("WebSocket URL must be non-blank and single-line");
        }
        try {
            final URI uri = new URI(value.trim());
            final String scheme = uri.getScheme();
            if (!Protocol.WS.name.equalsIgnoreCase(scheme) && !Protocol.WSS.name.equalsIgnoreCase(scheme)) {
                throw new ProtocolException("WebSocket URL must use ws or wss");
            }
            Address.from(uri);
            return uri;
        } catch (final URISyntaxException e) {
            throw new ProtocolException("Invalid WebSocket URL", e);
        }
    }

    /**
     * Validates a required value.
     *
     * @param value reference to validate
     * @param name  field name included in the validation failure
     * @param <T>   reference type
     * @return validated non-null reference
     */
    private static <T> T require(final T value, final String name) {
        return Assert.notNull(value, () -> new ValidateException(name + " must not be null"));
    }

    /**
     * WebSocket exchange builder.
     */
    public static class Builder {

        /**
         * Shared context.
         */
        private final Context context;

        /**
         * Target URI.
         */
        private URI uri;

        /**
         * Headers builder.
         */
        private Headers.Builder headers;

        /**
         * Time policy.
         */
        private Timeout timeout;

        /**
         * Optional guard.
         */
        private GuardRule guard;

        /**
         * Message filter.
         */
        private Filter filter;

        /**
         * Observer.
         */
        private EventObserver observer;

        /**
         * Outbound proxy policy inherited by the HTTP upgrade.
         */
        private ProxyPlan proxy;

        /**
         * Callback.
         */
        private Callback<WebSocketSession> callback;

        /**
         * Handler.
         */
        private Handler handler;

        /**
         * Optional demuxer builder.
         */
        private Demuxer.Builder demuxer;

        /**
         * Session lifecycle listener.
         */
        private Listener<? super WebSocketSession> listener;

        /**
         * Open handler.
         */
        private ConsumerX<WebSocketSession> openHandler;

        /**
         * Error handler.
         */
        private ConsumerX<Throwable> errorHandler;

        /**
         * Creates a builder.
         *
         * @param context shared context
         */
        public Builder(final Context context) {
            this.context = context;
            this.headers = Headers.builder();
            this.timeout = Timeout.from(context.options());
            this.observer = EventObserver.noop();
            this.proxy = ProxyPlan.inherit();
            this.callback = null;
            this.handler = Demuxer.noop();
            this.listener = null;
            this.openHandler = session -> {
            };
            this.errorHandler = cause -> {
            };
        }

        /**
         * Builds an exchange specification.
         *
         * @return immutable WebSocket exchange built from the current configuration
         */
        public WebSocketX build() {
            Assert.notNull(uri, () -> new ValidateException("WebSocket target must be set"));
            return new WebSocketX(this);
        }

        /**
         * Creates a call for a built exchange.
         *
         * @return new single-use call for the built exchange
         */
        public Call<WebSocketSession> call() {
            return build().call();
        }

        /**
         * Sets callback.
         *
         * @param callback call-lifecycle callback for asynchronous opening
         * @return this builder
         */
        public Builder callback(final Callback<WebSocketSession> callback) {
            this.callback = callback;
            return this;
        }

        /**
         * Registers a channel message handler.
         *
         * @param channel channel id
         * @param handler handler invoked for messages on the channel
         * @return this builder
         */
        public Builder channel(final String channel, final Handler handler) {
            demuxer().channel(channel, handler);
            return this;
        }

        /**
         * Sets the header used for channel lookup.
         *
         * @param name header name
         * @return this builder
         */
        public Builder channelHeader(final String name) {
            demuxer().header(name);
            return this;
        }

        /**
         * Connects a built exchange.
         *
         * @return connected WebSocket session
         */
        public WebSocketSession connect() {
            return open();
        }

        /**
         * Bypasses configured and system proxies for the upgrade request.
         *
         * @return this builder
         */
        public Builder directProxy() {
            return proxy(ProxyPlan.direct());
        }

        /**
         * Enqueues a built exchange asynchronously.
         *
         * @return enqueued call for the built exchange
         */
        public Call<WebSocketSession> enqueue() {
            return build().enqueue();
        }

        /**
         * Executes a built exchange.
         *
         * @return WebSocket session produced by synchronous execution
         */
        public WebSocketSession execute() {
            return build().execute();
        }

        /**
         * Sets fallback message handler for unmatched channels.
         *
         * @param handler fallback handler
         * @return this builder
         */
        public Builder fallback(final Handler handler) {
            demuxer().fallback(handler);
            return this;
        }

        /**
         * Sets message filter.
         *
         * @param filter applied to WebSocket messages
         * @return this builder
         */
        public Builder filter(final Filter filter) {
            this.filter = filter;
            return this;
        }

        /**
         * Sets guard.
         *
         * @param guard rule applied to WebSocket messages
         * @return this builder
         */
        public Builder guard(final GuardRule guard) {
            this.guard = guard;
            return this;
        }

        /**
         * Appends a header.
         *
         * @param name  header name
         * @param value header value
         * @return this builder
         */
        public Builder header(final String name, final String value) {
            headers.add(name, value);
            return this;
        }

        /**
         * Merges headers.
         *
         * @param headers HTTP upgrade headers whose values are appended
         * @return this builder
         */
        public Builder headers(final Headers headers) {
            this.headers.addAll(require(headers, "Headers"));
            return this;
        }

        /**
         * Uses a fixed HTTP proxy for the upgrade request.
         *
         * @param proxy non-null plain HTTP proxy address
         * @return this builder
         */
        public Builder httpProxy(final Address proxy) {
            return proxy(ProxyPlan.http(require(proxy, "HTTP proxy")));
        }

        /**
         * Inherits the context-level network proxy policy for the upgrade request.
         *
         * @return this builder
         */
        public Builder inheritProxy() {
            return proxy(ProxyPlan.inherit());
        }

        /**
         * Sets lifecycle listener.
         *
         * @param listener lifecycle listener
         * @return this builder
         */
        public Builder listener(final Listener<? super WebSocketSession> listener) {
            this.listener = listener;
            return this;
        }

        /**
         * Sets the event observer used by this WebSocket session.
         *
         * @param observer observer implementation, or {@code null} to disable observation
         * @return this builder
         */
        public Builder observe(final EventObserver observer) {
            this.observer = observer == null ? EventObserver.noop() : observer;
            return this;
        }

        /**
         * Sets error handler.
         *
         * @param handler consumer invoked when opening fails, or {@code null} for no action
         * @return this builder
         */
        public Builder onError(final ConsumerX<Throwable> handler) {
            this.errorHandler = handler == null ? cause -> {
            } : handler;
            return composeCallback();
        }

        /**
         * Sets message handler.
         *
         * @param handler message handler, or {@code null} to install a no-op handler
         * @return this builder
         */
        public Builder onMessage(final Handler handler) {
            this.handler = handler == null ? Demuxer.noop() : handler;
            this.demuxer = null;
            return this;
        }

        /**
         * Sets open handler.
         *
         * @param handler consumer invoked after a session opens, or {@code null} for no action
         * @return this builder
         */
        public Builder onOpen(final ConsumerX<WebSocketSession> handler) {
            this.openHandler = handler == null ? session -> {
            } : handler;
            return composeCallback();
        }

        /**
         * Sets a UTF-8 text message handler.
         *
         * @param handler UTF-8 text consumer, or {@code null} to install a no-op handler
         * @return this builder
         */
        public Builder onText(final ConsumerX<String> handler) {
            return onMessage(Demuxer.text(handler));
        }

        /**
         * Opens a built exchange.
         *
         * @return opened WebSocket session
         */
        public WebSocketSession open() {
            return build().open();
        }

        /**
         * Sets the Sec-WebSocket-Protocol header.
         *
         * @param protocol protocol value
         * @return this builder
         */
        public Builder protocol(final String protocol) {
            headers.set(Http.WebSocket.PROTOCOL, protocol);
            return this;
        }

        /**
         * Sets the outbound proxy policy for the upgrade request.
         *
         * @param proxy non-null policy propagated to the HTTP upgrade request
         * @return this builder
         */
        public Builder proxy(final ProxyPlan proxy) {
            this.proxy = require(proxy, "Proxy plan");
            return this;
        }

        /**
         * Sets a custom message channel resolver.
         *
         * @param resolver function that resolves a channel identifier from each message
         * @return this builder
         */
        public Builder resolver(final FunctionX<Message, String> resolver) {
            demuxer().resolver(resolver);
            return this;
        }

        /**
         * Uses a fixed SOCKS5 proxy for the upgrade request.
         *
         * @param proxy non-null plain stream address of the SOCKS5 server
         * @return this builder
         */
        public Builder socksProxy(final Address proxy) {
            return proxy(ProxyPlan.socks(require(proxy, "SOCKS proxy")));
        }

        /**
         * Resolves the upgrade request through the current system proxy selector.
         *
         * @return this builder
         */
        public Builder systemProxy() {
            return proxy(ProxyPlan.system());
        }

        /**
         * Sets timeout.
         *
         * @param timeout non-negative duration assigned to every timeout phase
         * @return this builder
         */
        public Builder timeout(final Duration timeout) {
            this.timeout = Timeout.of(timeout);
            return this;
        }

        /**
         * Sets timeout.
         *
         * @param timeout complete WebSocket timeout policy
         * @return this builder
         */
        public Builder timeout(final Timeout timeout) {
            this.timeout = require(timeout, "Timeout");
            return this;
        }

        /**
         * Sets target URL.
         *
         * @param url raw WebSocket target URL
         * @return this builder
         */
        public Builder to(final String url) {
            this.uri = parseTarget(url);
            return this;
        }

        /**
         * Sets target URL.
         *
         * @param url raw WebSocket target URL forwarded to {@link #to(String)}
         * @return this builder
         */
        public Builder url(final String url) {
            return to(url);
        }

        /**
         * Composes open and error handlers into a callback.
         *
         * @return this builder
         */
        private Builder composeCallback() {
            this.callback = new Callback<>() {

                /**
                 * Forwards an open failure to the configured error handler.
                 *
                 * @param cause failure cause
                 */
                @Override
                public void failure(final Throwable cause) {
                    errorHandler.accept(cause);
                }

                /**
                 * Forwards a successful open session to the configured open handler.
                 *
                 * @param value opened WebSocket session
                 */
                @Override
                public void success(final WebSocketSession value) {
                    openHandler.accept(value);
                }

            };
            return this;
        }

        /**
         * Returns the demuxer builder.
         *
         * @return lazily initialized channel demultiplexer builder
         */
        private Demuxer.Builder demuxer() {
            if (demuxer == null) {
                demuxer = Demuxer.builder();
            }
            return demuxer;
        }

    }

}
