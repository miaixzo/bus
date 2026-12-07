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

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.lang.Symbol;

/**
 * Ini file's Section
 *
 * @author Kimi Liu
 */
public class IniSectionService extends AbstractElement implements IniSection {

    @Serial
    private static final long serialVersionUID = 2552535000001L;

    /**
     * list of properties, or empty
     */
    private List<IniProperty> properties;

    /**
     * Creates a section from a normalized value.
     *
     * @param value      normalized section value
     * @param lineNumber source line number
     */
    public IniSectionService(String value, int lineNumber) {
        super(value, Symbol.C_BRACKET_LEFT + value + Symbol.C_BRACKET_RIGHT, lineNumber);
        properties = new ArrayList<>();
    }

    /**
     * Creates a section with an explicit original source line.
     *
     * @param value         normalized section value
     * @param originalValue original section line
     * @param lineNumber    source line number
     */
    public IniSectionService(String value, String originalValue, int lineNumber) {
        super(value, originalValue, lineNumber);
        properties = new ArrayList<>();
    }

    /**
     * Creates a section with an explicit property-list supplier.
     *
     * @param value         normalized section value
     * @param originalValue original section line
     * @param lineNumber    source line number
     * @param listSupplier  property-list supplier
     */
    public IniSectionService(String value, String originalValue, int lineNumber,
            SupplierX<List<IniProperty>> listSupplier) {
        super(value, originalValue, lineNumber);
        properties = listSupplier.get();
    }

    /**
     * Creates a section with an attached comment.
     *
     * @param value      normalized section value
     * @param lineNumber source line number
     * @param comment    section comment
     */
    public IniSectionService(String value, int lineNumber, IniComment comment) {
        super(value, Symbol.C_BRACKET_LEFT + value + Symbol.C_BRACKET_RIGHT, lineNumber, comment);
        properties = new ArrayList<>();
    }

    /**
     * Creates a section with an original source line and attached comment.
     *
     * @param value         normalized section value
     * @param originalValue original section line
     * @param lineNumber    source line number
     * @param comment       section comment
     */
    public IniSectionService(String value, String originalValue, int lineNumber, IniComment comment) {
        super(value, originalValue, lineNumber, comment);
        properties = new ArrayList<>();
    }

    /**
     * Creates a section with an original source line, attached comment, and property-list supplier.
     *
     * @param value         normalized section value
     * @param originalValue original section line
     * @param lineNumber    source line number
     * @param comment       section comment
     * @param listSupplier  property-list supplier
     */
    public IniSectionService(String value, String originalValue, int lineNumber, IniComment comment,
            SupplierX<List<IniProperty>> listSupplier) {
        super(value, originalValue, lineNumber, comment);
        properties = listSupplier.get();
    }

    /**
     * If the {@code value} changed, change the originalValue
     *
     * @param newValue when {@code value} changes, like {@link #setValue(String)} or {@link #setValue(FunctionX)}
     * @return new originalValue
     */
    @Override
    protected String valueChanged(String newValue) {
        return Symbol.BRACKET_LEFT + newValue + Symbol.BRACKET_RIGHT;
    }

    /**
     * toString, with all iniProperties value.
     *
     * @return string with properties value.
     */
    @Override
    public String toPropertiesString() {
        StringJoiner joiner = new StringJoiner(System.getProperty(Keys.LINE_SEPARATOR, Symbol.LF));
        joiner.add(toString());
        for (IniProperty p : this) {
            joiner.add(p);
        }
        return joiner.toString();
    }

    /**
     * get IniProperty list. will copy a new list.
     *
     * @return list.
     */
    @Override
    public List<IniProperty> getList() {
        return new ArrayList<>(properties);
    }

    /**
     * get IniProperty list. will copy a new list.
     *
     * @param listSupplier ini property list supplier
     * @return list.
     */
    @Override
    public List<IniProperty> getList(SupplierX<List<IniProperty>> listSupplier) {
        List<IniProperty> list = listSupplier.get();
        list.addAll(properties);
        return list;
    }

    /**
     * if you want to get the {@code IniProperty} list, use {@link #getList()} or {@link #getList(SupplierX)}.
     *
     * @return the real list.
     */
    @Override
    public List<IniProperty> getProxyList() {
        return properties;
    }

    /**
     * Returns whether this {@code IniSectionService} is empty.
     *
     * @return {@code true} if this {@code IniSectionService} holds no elements or content
     */
    @Override
    public boolean isEmpty() {
        return super.isEmpty();
    }

}
