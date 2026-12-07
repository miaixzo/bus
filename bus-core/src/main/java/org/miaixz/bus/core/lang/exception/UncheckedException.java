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
package org.miaixz.bus.core.lang.exception;

import java.io.Serial;

import org.miaixz.bus.core.basic.normal.Errors;

/**
 * Unchecked exception carrying an immutable snapshot of an error code and description. The description can be localized
 * through the error registry.
 *
 * @author Kimi Liu
 */
public class UncheckedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 2536912255393L;

    /**
     * Error snapshot for exceptions constructed without an error code or description.
     */
    private static final Errors.Entry EMPTY_ERROR = Errors.Entry.of(null, null);

    /**
     * The error code and original description associated with this exception.
     */
    private final Errors.Entry error;

    /**
     * Constructs a new UncheckedException with no detail message.
     */
    protected UncheckedException() {
        super();
        this.error = EMPTY_ERROR;
    }

    /**
     * Constructs a new UncheckedException with the specified cause.
     *
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    protected UncheckedException(final Throwable cause) {
        super(cause);
        this.error = EMPTY_ERROR;
    }

    /**
     * Constructs a new UncheckedException with the specified detail message.
     *
     * @param desc The detail message.
     */
    protected UncheckedException(final String desc) {
        super(desc);
        this.error = Errors.Entry.of(null, desc);
    }

    /**
     * Constructs a new UncheckedException with the specified error object.
     *
     * @param errors The error object containing error code and message.
     */
    public UncheckedException(final Errors errors) {
        this(Errors.Entry.of(errors));
    }

    /**
     * Constructs a new UncheckedException with the specified detail message and cause.
     *
     * @param desc  The detail message.
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    protected UncheckedException(final String desc, final Throwable cause) {
        super(desc, cause);
        this.error = Errors.Entry.of(null, desc);
    }

    /**
     * Constructs a new UncheckedException with the specified error code and detail message.
     *
     * @param code The error code.
     * @param desc The detail message.
     */
    public UncheckedException(final String code, final String desc) {
        super(desc);
        this.error = Errors.Entry.of(code, desc);
    }

    /**
     * Constructs a new UncheckedException with the specified error code, detail message, and cause.
     *
     * @param code  The error code.
     * @param desc  The detail message.
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    public UncheckedException(final String code, final String desc, final Throwable cause) {
        super(desc, cause);
        this.error = Errors.Entry.of(code, desc);
    }

    /**
     * Constructs a new UncheckedException with the specified error object and cause.
     *
     * @param errors The error object containing error code and message.
     * @param cause  The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    public UncheckedException(final Errors errors, final Throwable cause) {
        this(Errors.Entry.of(errors), cause);
    }

    /**
     * Creates a runtime failure using the stored error entry.
     *
     * @param error error information supplied by the caller
     */
    private UncheckedException(Errors.Entry error) {
        super(error.getValue() != null ? error.getValue() : error.getReference());
        this.error = error;
    }

    /**
     * Creates a runtime failure using the stored error entry.
     *
     * @param error error information supplied by the caller
     * @param cause original diagnostic failure
     */
    private UncheckedException(Errors.Entry error, Throwable cause) {
        super(error.getValue() != null ? error.getValue() : error.getReference(), cause);
        this.error = error;
    }

    /**
     * Constructs a new UncheckedException with the specified detail message format and arguments.
     *
     * @param format The format string for the detail message.
     * @param args   The arguments referenced by the format specifiers in the format string.
     */
    protected UncheckedException(final String format, final Object... args) {
        this(String.format(format, args));
    }

    /**
     * Constructs a new UncheckedException with the specified cause, detail message format, and arguments.
     *
     * @param cause  The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     * @param format The format string for the detail message.
     * @param args   The arguments referenced by the format specifiers in the format string.
     */
    protected UncheckedException(final Throwable cause, final String format, final Object... args) {
        this(String.format(format, args), cause);
    }

    /**
     * Constructs a new UncheckedException with the specified detail message, cause, suppression enabled or disabled,
     * and writable stack trace enabled or disabled.
     *
     * @param desc               The detail message.
     * @param cause              The cause (which is saved for later retrieval by the {@link Throwable#getCause()}
     *                           method).
     * @param enableSuppression  Whether or not suppression is enabled or disabled.
     * @param writableStackTrace Whether or not the stack trace should be writable.
     */
    protected UncheckedException(final String desc, final Throwable cause, final boolean enableSuppression,
            final boolean writableStackTrace) {
        super(desc, cause, enableSuppression, writableStackTrace);
        this.error = Errors.Entry.of(null, desc);
    }

    /**
     * Returns the stored error code and original description.
     *
     * @return The immutable error snapshot.
     */
    public Errors.Entry getError() {
        return this.error;
    }

    /**
     * Returns the resolved exception message.
     *
     * @return The resolved exception message.
     */
    @Override
    public String getMessage() {
        return Errors.message(error.getKey(), error.getValue(), super.getMessage());
    }

    /**
     * Returns the localized exception message.
     *
     * @return The localized exception message.
     */
    @Override
    public String getLocalizedMessage() {
        return Errors.localizedMessage(error.getKey(), error.getValue(), super.getLocalizedMessage());
    }

}
