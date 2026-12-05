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
package org.miaixz.bus.image.galaxy.data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

import org.miaixz.bus.core.lang.Symbol;

/**
 * One step in a nested DICOM sequence path, identifying the sequence tag, optional private creator and item index.
 *
 * @author Kimi Liu
 */
public class ItemPointer implements Serializable {

    @Serial
    private static final long serialVersionUID = 2556210151501L;

    /**
     * The sequence tag value.
     */
    public final int sequenceTag;

    /**
     * The private creator value.
     */
    public final String privateCreator;

    /**
     * The item index value.
     */
    public final int itemIndex;

    /**
     * Creates a new instance.
     *
     * @param sequenceTag the sequence tag.
     */
    public ItemPointer(int sequenceTag) {
        this(null, sequenceTag, -1);
    }

    /**
     * Creates a new instance.
     *
     * @param sequenceTag the sequence tag.
     * @param itemIndex   the item index.
     */
    public ItemPointer(int sequenceTag, int itemIndex) {
        this(null, sequenceTag, itemIndex);
    }

    /**
     * Creates a new instance.
     *
     * @param privateCreator the private creator.
     * @param sequenceTag    the sequence tag.
     */
    public ItemPointer(String privateCreator, int sequenceTag) {
        this(privateCreator, sequenceTag, -1);
    }

    /**
     * Creates a new instance.
     *
     * @param privateCreator the private creator.
     * @param sequenceTag    the sequence tag.
     * @param itemIndex      the item index.
     */
    public ItemPointer(String privateCreator, int sequenceTag, int itemIndex) {
        this.sequenceTag = sequenceTag;
        this.privateCreator = privateCreator;
        this.itemIndex = itemIndex;
    }

    /**
     * Executes the equals ignore item index operation.
     *
     * @param that the that.
     * @return true if the condition is met; otherwise false.
     */
    public boolean equalsIgnoreItemIndex(ItemPointer that) {
        return sequenceTag == that.sequenceTag && Objects.equals(privateCreator, that.privateCreator);
    }

    /**
     * Compares this instance with another object for equality.
     *
     * @param o the o.
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (o == null || getClass() != o.getClass())
            return false;
        ItemPointer that = (ItemPointer) o;
        return sequenceTag == that.sequenceTag && itemIndex == that.itemIndex
                && Objects.equals(privateCreator, that.privateCreator);
    }

    /**
     * Returns the hash code.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public int hashCode() {
        return Objects.hash(sequenceTag, privateCreator, itemIndex);
    }

    /**
     * Returns the string representation.
     *
     * @return the string representation.
     */
    @Override
    public String toString() {
        return "ItemPointer{" + "sequenceTag=" + sequenceTag + ", privateCreator='" + privateCreator
                + Symbol.C_SINGLE_QUOTE + ", itemIndex=" + itemIndex + Symbol.C_BRACE_RIGHT;
    }

}
