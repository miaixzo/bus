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

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks the current sequence-item path as a dataset traversal enters and leaves nested items.
 *
 * @author Kimi Liu
 */
public abstract class ItemPointerVisitor implements SequenceVisitor {

    /**
     * The item pointers value.
     */
    protected final List<ItemPointer> itemPointers = new ArrayList<>(4);

    /**
     * Constructs a new ItemPointerVisitor instance.
     */
    public ItemPointerVisitor() {
        // No initialization required.
    }

    /**
     * Executes the start item operation.
     *
     * @param sqTag     the sq tag.
     * @param itemIndex the item index.
     */
    @Override
    public void startItem(int sqTag, int itemIndex) {
        itemPointers.add(new ItemPointer(sqTag, itemIndex));
    }

    /**
     * Executes the end item operation.
     */
    @Override
    public void endItem() {
        itemPointers.remove(itemPointers.size() - 1);
    }

}
