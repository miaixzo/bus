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
package org.miaixz.bus.setting.nimble.ini;

import java.util.List;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.setting.magic.ProxyList;

/**
 * Ini file's Section
 *
 * @author Kimi Liu
 */
public interface IniSection extends ProxyList<IniProperty>, IniElement {

    /**
     * toString, with all iniProperties value.
     *
     * @return string with properties value.
     */
    String toPropertiesString();

    /**
     * get IniProperty list. will copy a new list.
     *
     * @return list.
     */
    List<IniProperty> getList();

    /**
     * get IniProperty list. will copy a new list.
     *
     * @param listSupplier ini property list supplier
     * @return list.
     */
    List<IniProperty> getList(SupplierX<List<IniProperty>> listSupplier);

    /**
     * Returns whether this {@code IniSection} is empty.
     *
     * @return {@code true} if this {@code IniSection} holds no elements or content
     */
    @Override
    default boolean isEmpty() {
        return ProxyList.super.isEmpty();
    }

}
