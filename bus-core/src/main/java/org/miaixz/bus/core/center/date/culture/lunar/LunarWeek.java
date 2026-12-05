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
package org.miaixz.bus.core.center.date.culture.lunar;

import java.util.List;

import org.miaixz.bus.core.center.date.culture.parts.AbstractMonth;
import org.miaixz.bus.core.center.date.culture.parts.AbstractWeek;
import org.miaixz.bus.core.center.date.culture.parts.WeekParts;

/**
 * Represents a week in the Lunar calendar.
 *
 * @author Kimi Liu
 */
public class LunarWeek extends AbstractWeek {

    /**
     * Constructs a LunarWeek instance.
     *
     * @param year  the lunar year
     * @param month the lunar month
     * @param index the week index (0-5)
     * @param start the starting day of week (1-7 for Monday-Sunday, 0 for Sunday)
     */
    public LunarWeek(int year, int month, int index, int start) {
        super(year, month, index, start);
        validate(year, month, index, start);
    }

    /**
     * Creates a LunarWeek from year, month, index, and start day.
     *
     * @param year  the lunar year
     * @param month the lunar month
     * @param index the week index (0-5)
     * @param start the starting day of week (1-7 for Monday-Sunday, 0 for Sunday)
     * @return a new LunarWeek instance
     */
    public static LunarWeek fromYm(int year, int month, int index, int start) {
        return new LunarWeek(year, month, index, start);
    }

    /**
     * Validates the lunar year, month, week index, and start day.
     *
     * @param year  the lunar year
     * @param month the lunar month
     * @param index the week index
     * @param start the starting day of week
     * @throws IllegalArgumentException if the parameters are invalid
     */
    public static void validate(int year, int month, int index, int start) {
        WeekParts.validate(index, start);
        LunarMonth m = LunarMonth.fromYm(year, month);
        if (index >= m.getWeekCount(start)) {
            throw new IllegalArgumentException(String.format("illegal lunar week index: %d in month: %s", index, m));
        }
    }

    /**
     * Gets the lunar month for this week.
     *
     * @return the lunar month
     */
    public LunarMonth getLunarMonth() {
        return LunarMonth.fromYm(year, month);
    }

    /**
     * Gets the abstract month containing this week.
     *
     * @return the abstract month
     */
    @Override
    public AbstractMonth getAbstractMonth() {
        return getLunarMonth();
    }

    /**
     * Gets the name of this week (e.g., "第一周", "第二周").
     *
     * @return the week name
     */
    public String getName() {
        return NAMES[index];
    }

    /**
     * Gets the lunar week that is n weeks after this week.
     *
     * @param n the number of weeks to advance (can be negative)
     * @return the lunar week after n weeks
     */
    public LunarWeek next(int n) {
        AbstractWeek w = super.next(n);
        return fromYm(w.getYear(), w.getMonth(), w.getIndex(), start);
    }

    /**
     * Gets the first day of this week.
     *
     * @return the first lunar day of this week
     */
    public LunarDay getFirstDay() {
        LunarDay firstDay = LunarDay.fromYmd(year, month, 1);
        return firstDay.next(index * 7 - indexOf(firstDay.getWeek().getIndex() - start, 7));
    }

    /**
     * Gets the list of lunar days in this week.
     *
     * @return the list of 7 lunar days
     */
    public List<LunarDay> getDays() {
        LunarDay day = getFirstDay();
        return buildList(7, i -> i == 0 ? day : day.next(i));
    }

    /**
     * Checks if this object equals another object.
     *
     * @param o the object to compare with
     * @return true if the objects are equal, false otherwise
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof LunarWeek && getFirstDay().equals(((LunarWeek) o).getFirstDay());
    }

    /**
     * Returns a hash consistent with first-day equality.
     *
     * @return the hash of the first day
     */
    @Override
    public int hashCode() {
        return getFirstDay().hashCode();
    }

}
