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

import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.core.center.date.culture.parts.AbstractMonth;
import org.miaixz.bus.core.center.date.culture.parts.AbstractYear;

/**
 * Represents a month in the Gregorian calendar.
 *
 * @author Kimi Liu
 */
public class SolarMonth extends AbstractMonth {

    /**
     * Localized month labels for January through December.
     */
    public static final String[] NAMES = { "1月", "2月", "3月", "4月", "5月", "6月", "7月", "8月", "9月", "10月", "11月", "12月" };

    /**
     * Number of days in each month for a non-leap year.
     */
    public static final int[] DAYS = { 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31 };

    /**
     * Constructs a SolarMonth instance.
     *
     * @param year  the year (1-9999)
     * @param month the month (1-12)
     * @throws IllegalArgumentException if the month is invalid
     */
    public SolarMonth(int year, int month) {
        super(year, month);
        validate(year, month);
    }

    /**
     * Creates a SolarMonth from year and month.
     *
     * @param year  the year (1-9999)
     * @param month the month (1-12)
     * @return a new SolarMonth instance
     */
    public static SolarMonth fromYm(int year, int month) {
        return new SolarMonth(year, month);
    }

    /**
     * Validates the year and month.
     *
     * @param year  the year
     * @param month the month
     * @throws IllegalArgumentException if validation fails
     */
    public static void validate(int year, int month) {
        validateRange(month, 1, 12, "solar month");
        SolarYear.validate(year);
    }

    /**
     * Gets the solar year containing this month.
     *
     * @return the SolarYear
     */
    public SolarYear getSolarYear() {
        return SolarYear.fromYear(year);
    }

    /**
     * Gets the abstract year containing this month.
     *
     * @return the abstract year
     */
    @Override
    public AbstractYear getAbstractYear() {
        return getSolarYear();
    }

    /**
     * Gets the number of days in this month. Note: October 1582 has only 21 days due to the Gregorian calendar reform.
     *
     * @return the number of days in this month
     */
    public int getDayCount() {
        return getDayCount(year, month);
    }

    /**
     * Gets the number of days in the given month, accounting for the Gregorian calendar reform.
     *
     * @param year  the solar year
     * @param month the solar month (1-12)
     * @return the number of days
     */
    public static int getDayCount(int year, int month) {
        if (1582 == year && 10 == month) {
            return 21;
        }
        int d = DAYS[month - 1];
        // Leap year adds one day to February
        if (2 == month && SolarYear.isLeap(year)) {
            d++;
        }
        return d;
    }

    /**
     * Gets the index of this month within the year (0-11, where 0=January).
     *
     * @return the month index within the year
     */
    public int getIndexInYear() {
        return month - 1;
    }

    /**
     * Gets the solar quarter containing this month.
     *
     * @return the SolarQuarter
     */
    public SolarQuarter getQuarter() {
        return SolarQuarter.fromIndex(year, getIndexInYear() / 3);
    }

    /**
     * Gets the name of this month.
     *
     * @return the name of this month
     */
    @Override
    public String getName() {
        return NAMES[getIndexInYear()];
    }

    /**
     * Gets the next or previous month.
     *
     * @param n the number of months to move (positive for forward, negative for backward)
     * @return the SolarMonth n months from this one
     */
    public SolarMonth next(int n) {
        int i = month - 1 + n;
        return fromYm((year * 12 + i) / 12, indexOf(i, 12) + 1);
    }

    /**
     * Gets the list of weeks in this month.
     *
     * @param start the start day of week (1=Monday, 2=Tuesday, ..., 0=Sunday)
     * @return a list of SolarWeek objects in this month
     */
    public List<SolarWeek> getWeeks(int start) {
        return buildList(getWeekCount(start), i -> SolarWeek.fromYm(year, month, i, start));
    }

    /**
     * Gets the list of days in this month.
     *
     * @return a list of SolarDay objects in this month
     */
    public List<SolarDay> getDays() {
        if (1582 == year && 10 == month) {
            List<SolarDay> days = new ArrayList<>(21);
            for (int day = 1; day <= 4; day++) {
                days.add(SolarDay.fromYmd(year, month, day));
            }
            for (int day = 15; day <= 31; day++) {
                days.add(SolarDay.fromYmd(year, month, day));
            }
            return days;
        }
        return buildDays(i -> SolarDay.fromYmd(year, month, i));
    }

    /**
     * Gets the first day of this month.
     *
     * @return the first SolarDay of this month
     */
    public SolarDay getFirstDay() {
        return SolarDay.fromYmd(year, month, 1);
    }

}
