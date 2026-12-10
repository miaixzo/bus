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
package org.miaixz.bus.core.center;

import java.util.Spliterator;
import java.util.function.Consumer;

import org.miaixz.bus.core.center.function.FunctionX;

/**
 * A {@link Spliterator} that provides a transformed view of a source spliterator. This implementation wraps an existing
 * {@code Spliterator} and applies a transformation function to each element as it is consumed. It is a lightweight,
 * non-interfering way to create a functionally transformed sequence of elements.
 *
 * @param <F> The type of elements in the source spliterator.
 * @param <T> The type of elements in the transformed spliterator.
 * @author Kimi Liu
 */
public class TransSpliterator<F, T> implements Spliterator<T> {

    /**
     * The underlying source spliterator that provides the original elements.
     */
    private final Spliterator<F> from;

    /**
     * The function used to transform each element from the source type {@code F} to the target type {@code T}.
     */
    private final FunctionX<? super F, ? extends T> function;

    /**
     * Constructs a new transforming spliterator that wraps the given source spliterator.
     *
     * @param from     The source {@link Spliterator} to wrap. Must not be {@code null}.
     * @param function The function to apply to each element for transformation. Must not be {@code null}.
     */
    public TransSpliterator(final Spliterator<F> from, final FunctionX<? super F, ? extends T> function) {
        this.from = from;
        this.function = function;
    }

    /**
     * Advances the spliterator and consumes the next element after applying the transformation function. The provided
     * action is performed on the transformed element.
     *
     * @param action The action to perform
     * @return {@code false} if no remaining elements existed upon entry to this method, else {@code true}.
     */
    @Override
    public boolean tryAdvance(final Consumer<? super T> action) {
        return from.tryAdvance(fromElement -> action.accept(function.apply(fromElement)));
    }

    /**
     * Applies the transformation function to each remaining element and then performs the given action on each
     * transformed element.
     *
     * @param action The action to perform
     */
    @Override
    public void forEachRemaining(final Consumer<? super T> action) {
        from.forEachRemaining(fromElement -> action.accept(function.apply(fromElement)));
    }

    /**
     * If the underlying spliterator can be partitioned, this method returns a new {@code TransSpliterator} covering a
     * portion of the elements. The new spliterator shares the same transformation function.
     *
     * @return transformed split of the source spliterator, or null when the source cannot split
     */
    @Override
    public Spliterator<T> trySplit() {
        final Spliterator<F> fromSplit = from.trySplit();
        return (fromSplit != null) ? new TransSpliterator<>(fromSplit, function) : null;
    }

    /**
     * Returns an estimate of the number of elements that would be encountered by a traversal, which is delegated to the
     * underlying source spliterator.
     *
     * @return the estimated number of elements, or {@link Long#MAX_VALUE} if infinite
     */
    @Override
    public long estimateSize() {
        return from.estimateSize();
    }

    /**
     * Returns the characteristics of this spliterator, which are derived from the source spliterator. This
     * implementation removes characteristics such as {@code DISTINCT}, {@code NONNULL}, and {@code SORTED} because the
     * transformation function is not guaranteed to preserve these properties. For example, a function might map
     * distinct elements to the same value or produce nulls from a non-null source.
     *
     * @return a set of characteristics
     */
    @Override
    public int characteristics() {
        return from.characteristics() & ~(Spliterator.DISTINCT | Spliterator.NONNULL | Spliterator.SORTED);
    }

}
