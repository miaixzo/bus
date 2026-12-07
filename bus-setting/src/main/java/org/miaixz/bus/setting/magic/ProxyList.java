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
package org.miaixz.bus.setting.magic;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;

/**
 * An interface representing a proxy for a {@link List}. It delegates all {@code List} operations to an underlying list
 * instance provided by the implementing class.
 *
 * @param <E> the type of elements in this list
 * @author Kimi Liu
 */
public interface ProxyList<E> extends List<E> {

    /**
     * Gets the underlying, real list that this proxy delegates to.
     *
     * @return The real list instance.
     */
    List<E> getProxyList();

    /**
     * Returns the number of elements in this {@code ProxyList}.
     *
     * @return the number of elements
     */
    @Override
    default int size() {
        return getProxyList().size();
    }

    /**
     * Returns whether this {@code ProxyList} is empty.
     *
     * @return {@code true} if this {@code ProxyList} holds no elements or content
     */
    @Override
    default boolean isEmpty() {
        return getProxyList().isEmpty();
    }

    /**
     * Returns whether this {@code ProxyList} contains the given object.
     *
     * @param o the object
     * @return {@code true} if the object is present
     */
    @Override
    default boolean contains(Object o) {
        return getProxyList().contains(o);
    }

    /**
     * Returns an iterator over the elements of this {@code ProxyList}.
     *
     * @return an iterator over the elements
     */
    @Override
    default Iterator<E> iterator() {
        return getProxyList().iterator();
    }

    /**
     * Returns the elements of this {@code ProxyList} as an array.
     *
     * @return an array of the elements
     */
    @Override
    default Object[] toArray() {
        return getProxyList().toArray();
    }

    /**
     * Returns the elements of this {@code ProxyList} as an array.
     *
     * @param a the array into which the elements are stored
     * @return an array of the elements
     */
    @Override
    default <T> T[] toArray(T[] a) {
        return getProxyList().toArray(a);
    }

    /**
     * Appends the given element to this {@code ProxyList}.
     *
     * @param property the element to append
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean add(E property) {
        return getProxyList().add(property);
    }

    /**
     * Removes the first occurrence of the given object from this {@code ProxyList}.
     *
     * @param o the object
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean remove(Object o) {
        return getProxyList().remove(o);
    }

    /**
     * Returns whether this {@code ProxyList} contains all elements of the given collection.
     *
     * @param c the collection
     * @return {@code true} if all elements are present
     */
    @Override
    default boolean containsAll(Collection<?> c) {
        return getProxyList().containsAll(c);
    }

    /**
     * Appends all elements of the given collection to this {@code ProxyList}.
     *
     * @param c the collection
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean addAll(Collection<? extends E> c) {
        return getProxyList().addAll(c);
    }

    /**
     * Inserts all elements of the given collection at the given index.
     *
     * @param index the index
     * @param c     the collection
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean addAll(int index, Collection<? extends E> c) {
        return getProxyList().addAll(index, c);
    }

    /**
     * Removes all elements of the given collection from this {@code ProxyList}.
     *
     * @param c the collection
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean removeAll(Collection<?> c) {
        return getProxyList().removeAll(c);
    }

    /**
     * Retains only the elements contained in the given collection.
     *
     * @param c the collection
     * @return {@code true} if this {@code ProxyList} changed
     */
    @Override
    default boolean retainAll(Collection<?> c) {
        return getProxyList().retainAll(c);
    }

    /**
     * Removes all elements from this {@code ProxyList}.
     */
    @Override
    default void clear() {
        getProxyList().clear();
    }

    /**
     * Returns the element at the given index.
     *
     * @param index the index
     * @return the element at the given index
     */
    @Override
    default E get(int index) {
        return getProxyList().get(index);
    }

    /**
     * Replaces the element at the given index.
     *
     * @param index   the index
     * @param element the annotated element
     * @return the previous element
     */
    @Override
    default E set(int index, E element) {
        return getProxyList().set(index, element);
    }

    /**
     * Inserts the given element at the given index.
     *
     * @param index   the index
     * @param element the annotated element
     */
    @Override
    default void add(int index, E element) {
        getProxyList().add(index, element);
    }

    /**
     * Removes the element at the given index.
     *
     * @param index the index
     * @return the removed element
     */
    @Override
    default E remove(int index) {
        return getProxyList().remove(index);
    }

    /**
     * Returns the index of the first occurrence of the given object.
     *
     * @param o the object
     * @return the index, or {@code -1} when absent
     */
    @Override
    default int indexOf(Object o) {
        return getProxyList().indexOf(o);
    }

    /**
     * Returns the index of the last occurrence of the given object.
     *
     * @param o the object
     * @return the index, or {@code -1} when absent
     */
    @Override
    default int lastIndexOf(Object o) {
        return getProxyList().lastIndexOf(o);
    }

    /**
     * Returns a list iterator over the elements of this {@code ProxyList}.
     *
     * @return a list iterator over the elements
     */
    @Override
    default ListIterator<E> listIterator() {
        return getProxyList().listIterator();
    }

    /**
     * Returns a list iterator over the elements of this {@code ProxyList}.
     *
     * @param index the index
     * @return a list iterator over the elements
     */
    @Override
    default ListIterator<E> listIterator(int index) {
        return getProxyList().listIterator(index);
    }

    /**
     * Returns a view of the elements in the given index range.
     *
     * @param fromIndex the inclusive start index
     * @param toIndex   the exclusive end index
     * @return the view of the range
     */
    @Override
    default List<E> subList(int fromIndex, int toIndex) {
        return getProxyList().subList(fromIndex, toIndex);
    }

}
