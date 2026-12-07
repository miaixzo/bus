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

import java.io.IOException;
import java.io.Serial;
import java.lang.reflect.InvocationTargetException;

import org.miaixz.bus.core.basic.normal.Errors;

/**
 * Represents an exception related to I/O operations or other relevant system issues.
 *
 * @author Kimi Liu
 */
public class RelevantException extends IOException {

    @Serial
    private static final long serialVersionUID = 2536880001830L;

    /**
     * Shared entry for failures created without an application code or description.
     */
    private static final Errors.Entry EMPTY_ERROR = Errors.Entry.of(null, null);

    /**
     * Immutable error data captured when the exception was created.
     */
    private final Errors.Entry error;

    /**
     * Constructs a new RelevantException with no detail message.
     */
    protected RelevantException() {
        super();
        this.error = EMPTY_ERROR;
    }

    /**
     * Constructs a new RelevantException with the specified cause.
     *
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    protected RelevantException(final Throwable cause) {
        super(cause);
        this.error = EMPTY_ERROR;
    }

    /**
     * Constructs a new RelevantException with the specified detail message.
     *
     * @param desc The detail message.
     */
    protected RelevantException(final String desc) {
        super(desc);
        this.error = Errors.Entry.of(null, desc);
    }

    /**
     * Constructs a new RelevantException with the specified error object.
     *
     * @param errors The error object containing error code and message.
     */
    protected RelevantException(final Errors errors) {
        this(Errors.Entry.of(errors));
    }

    /**
     * Constructs a new RelevantException with the specified error object and detail message.
     *
     * @param errors The error object containing error code.
     * @param desc   The detail message.
     */
    public RelevantException(final Errors errors, final String desc) {
        this(errors.getKey(), desc);
    }

    /**
     * Constructs a new RelevantException with the specified detail message and cause.
     *
     * @param desc  The detail message.
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    protected RelevantException(final String desc, final Throwable cause) {
        super(desc, cause);
        this.error = Errors.Entry.of(null, desc);
    }

    /**
     * Constructs a new RelevantException with the specified error code and detail message.
     *
     * @param code The error code.
     * @param desc The detail message.
     */
    protected RelevantException(final String code, final String desc) {
        super(desc);
        this.error = Errors.Entry.of(code, desc);
    }

    /**
     * Constructs a new RelevantException with the specified error code, detail message, and cause.
     *
     * @param code  The error code.
     * @param desc  The detail message.
     * @param cause The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    protected RelevantException(final String code, final String desc, final Throwable cause) {
        super(desc, cause);
        this.error = Errors.Entry.of(code, desc);
    }

    /**
     * Constructs a new RelevantException with the specified error object and cause.
     *
     * @param errors The error object containing error code and message.
     * @param cause  The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    public RelevantException(final Errors errors, final Throwable cause) {
        this(Errors.Entry.of(errors), cause);
    }

    /**
     * Creates an I/O failure using the stored error entry.
     *
     * @param error error information supplied by the caller
     */
    private RelevantException(Errors.Entry error) {
        super(error.getValue() != null ? error.getValue() : error.getReference());
        this.error = error;
    }

    /**
     * Creates an I/O failure using the stored error entry.
     *
     * @param error error information supplied by the caller
     * @param cause original diagnostic failure
     */
    private RelevantException(Errors.Entry error, Throwable cause) {
        super(error.getValue() != null ? error.getValue() : error.getReference(), cause);
        this.error = error;
    }

    /**
     * Constructs a new RelevantException with the specified error object, detail message, and cause.
     *
     * @param errors The error object containing error code.
     * @param desc   The detail message.
     * @param cause  The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     */
    public RelevantException(final Errors errors, final String desc, final Throwable cause) {
        this(errors.getKey(), desc, cause);
    }

    /**
     * Constructs a new RelevantException with the specified detail message format and arguments.
     *
     * @param format The format string for the detail message.
     * @param args   The arguments referenced by the format specifiers in the format string.
     */
    protected RelevantException(final String format, final Object... args) {
        this(String.format(format, args));
    }

    /**
     * Constructs a new RelevantException with the specified cause, detail message format, and arguments.
     *
     * @param cause  The cause (which is saved for later retrieval by the {@link Throwable#getCause()} method).
     * @param format The format string for the detail message.
     * @param args   The arguments referenced by the format specifiers in the format string.
     */
    protected RelevantException(final Throwable cause, final String format, final Object... args) {
        this(String.format(format, args), cause);
    }

    /**
     * Creates a new RelevantException indicating an unimplemented feature.
     *
     * @return A new RelevantException instance.
     */
    protected static RelevantException noImplement() {
        return new RelevantException("Not implement yet!");
    }

    /**
     * Creates a new RelevantException indicating an impossible scenario.
     *
     * @return A new RelevantException instance.
     */
    protected static RelevantException impossible() {
        return new RelevantException("r u kidding me?! It is impossible!");
    }

    /**
     * Unwraps the given throwable to its root cause if it's an {@link InvocationTargetException} or a
     * {@link RuntimeException} with a cause.
     *
     * @param e The throwable to unwrap.
     * @return The unwrapped throwable, or null if the input is null.
     */
    protected static Throwable unwrapThrow(final Throwable e) {
        if (null == e) {
            return null;
        }
        if (e instanceof InvocationTargetException) {
            InvocationTargetException itE = (InvocationTargetException) e;
            if (null != itE.getTargetException())
                return unwrapThrow(itE.getTargetException());
        }
        if (e instanceof RuntimeException && null != e.getCause()) {
            return unwrapThrow(e.getCause());
        }
        return e;
    }

    /**
     * Checks if the given throwable or any of its causes is of the specified cause type.
     *
     * @param e         The throwable to check.
     * @param causeType The class of the cause type to look for.
     * @return True if the throwable or any of its causes is of the specified type, false otherwise.
     */
    protected static boolean isCauseBy(final Throwable e, final Class<? extends Throwable> causeType) {
        if (e.getClass() == causeType)
            return true;
        Throwable cause = e.getCause();
        if (null == cause)
            return false;
        return isCauseBy(cause, causeType);
    }

    /**
     * Returns the immutable error entry.
     *
     * @return the immutable error entry
     */
    public Errors.Entry getError() {
        return error;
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
