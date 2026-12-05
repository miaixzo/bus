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
package org.miaixz.bus.core.center.date.culture.solar;

import java.util.List;

import org.miaixz.bus.core.center.date.culture.parts.AbstractMonth;
import org.miaixz.bus.core.center.date.culture.parts.AbstractWeek;
import org.miaixz.bus.core.center.date.culture.parts.WeekParts;

/**
 * Represents a week in the Gregorian calendar.
 * <p>
 * A week can start on any day of the week (configurable), and belongs to a specific month and year. Weeks are numbered
 * starting from 0 within each month.
 * </p>
 *
 * @author Kimi Liu
 */
public class SolarWeek extends AbstractWeek {

    /**
     * Constructs a SolarWeek instance.
     *
     * @param year  the year (1-9999)
     * @param month the month (1-12)
     * @param index the week index within the month (0-based)
     * @param start the start day of week (1=Monday, 2=Tuesday, ..., 0=Sunday)
     * @throws IllegalArgumentException if the parameters are invalid
     */
    public SolarWeek(int year, int month, int index, int start) {
        super(year, month, index, start);
        validate(year, month, index, start);
    }

    /**
     * Creates a SolarWeek from year, month, index, and start day.
     *
     * @param year  the year (1-9999)
     * @param month the month (1-12)
     * @param index the week index within the month (0-based)
     * @param start the start day of week (1=Monday, 2=Tuesday, ..., 0=Sunday)
     * @return a new SolarWeek instance
     */
    public static SolarWeek fromYm(int year, int month, int index, int start) {
        return new SolarWeek(year, month, index, start);
    }

    /**
     * Validates the week parameters.
     *
     * @param year  the year
     * @param month the month
     * @param index the week index
     * @param start the start day of week
     * @throws IllegalArgumentException if validation fails
     */
    public static void validate(int year, int month, int index, int start) {
        WeekParts.validate(index, start);
        SolarMonth m = SolarMonth.fromYm(year, month);
        if (index >= m.getWeekCount(start)) {
            throw new IllegalArgumentException(String.format("illegal solar week index: %d in month: %s", index, m));
        }
    }

    /**
     * Gets the solar month containing this week.
     *
     * @return the SolarMonth
     */
    public SolarMonth getSolarMonth() {
        return SolarMonth.fromYm(year, month);
    }

    /**
     * Gets the abstract month containing this week.
     *
     * @return the abstract month
     */
    @Override
    public AbstractMonth getAbstractMonth() {
        return getSolarMonth();
    }

    /**
     * Gets the index of this week within the year (0-based). Counts from the first week of the year.
     *
     * @return the week index within the year
     */
    public int getIndexInYear() {
        int i = 0;
        SolarDay firstDay = getFirstDay();
        // First week of this year
        SolarWeek w = SolarWeek.fromYm(year, 1, 0, start);
        while (!w.getFirstDay().equals(firstDay)) {
            w = w.next(1);
            i++;
        }
        return i;
    }

    /**
     * Gets the Chinese name of this week (e.g., "第一周", "第二周").
     *
     * @return the Chinese week name
     */
    public String getName() {
        return NAMES[index];
    }

    /**
     * Gets the next or previous week.
     *
     * @param n the number of weeks to move (positive for forward, negative for backward)
     * @return the SolarWeek n weeks from this one
     */
    public SolarWeek next(int n) {
        AbstractWeek w = super.next(n);
        return fromYm(w.getYear(), w.getMonth(), w.getIndex(), start);
    }

    /**
     * Gets the first day of this week.
     *
     * @return the first SolarDay of this week
     */
    public SolarDay getFirstDay() {
        SolarDay firstDay = SolarDay.fromYmd(year, month, 1);
        return firstDay.next(index * 7 - indexOf(firstDay.getWeek().getIndex() - start, 7));
    }

    /**
     * Gets the list of days in this week.
     *
     * @return a list of 7 SolarDay objects in this week
     */
    public List<SolarDay> getDays() {
        SolarDay day = getFirstDay();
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
        return o instanceof SolarWeek && getFirstDay().equals(((SolarWeek) o).getFirstDay());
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
