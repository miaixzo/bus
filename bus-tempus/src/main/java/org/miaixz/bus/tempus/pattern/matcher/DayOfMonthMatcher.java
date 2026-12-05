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
package org.miaixz.bus.tempus.pattern.matcher;

import java.io.Serial;
import java.util.List;

import org.miaixz.bus.core.center.date.Month;

/**
 * A matcher for the day-of-month field in a cron expression. This class handles the complexity of matching days,
 * considering that the number of days varies per month and the existence of leap years. It has special logic for the
 * 'L' (last day of the month) token.
 *
 * @author Kimi Liu
 */
public class DayOfMonthMatcher extends BoolArrayMatcher {

    @Serial
    private static final long serialVersionUID = 2558312662383L;

    /**
     * Sentinel used by the parser for an explicitly requested last day of the month.
     */
    private static final int LAST_DAY = 32;

    /**
     * Constructs a new DayOfMonthMatcher.
     *
     * @param intValueList A list of integer values for the days to match.
     */
    public DayOfMonthMatcher(final List<Integer> intValueList) {
        super(intValueList);
    }

    /**
     * Gets the last day of the given month.
     *
     * @param month      The month (1-based).
     * @param isLeapYear Whether it is a leap year.
     * @return The last day of the month.
     */
    private static int getLastDay(final int month, final boolean isLeapYear) {
        return Month.getLastDay(month - 1, isLeapYear);
    }

    /**
     * Checks if the given day of the month matches this matcher for a specific month and year.
     *
     * @param value      The day of the month to check.
     * @param month      The actual month (1-based).
     * @param isLeapYear Whether it is a leap year.
     * @return {@code true} if it matches, {@code false} otherwise.
     */
    public boolean match(final int value, final int month, final boolean isLeapYear) {
        return (super.test(value) // Matches a specific day defined in the list
                // Or matches the last day of the month if 'L' (represented by 32) was specified.
                || matchLastDay(value, getLastDay(month, isLeapYear)));
    }

    /**
     * Gets the next matching value at or after the given value for a specific month. If the expression contains 'L'
     * (last day), this method correctly handles the varying number of days in each month.
     *
     * @param value      The value to start searching from.
     * @param month      The month (1-based).
     * @param isLeapYear Whether it is a leap year.
     * @return The next matching value.
     */
    public int nextAfter(int value, final int month, final boolean isLeapYear) {
        final int minValue = getMinValue(month, isLeapYear);
        if (value > minValue) {
            final boolean[] bValues = this.bValues;
            final int lastDay = getLastDay(month, isLeapYear);
            while (value <= lastDay && value < bValues.length) {
                if (bValues[value] || (value == lastDay && test(LAST_DAY))) {
                    return value;
                }
                value++;
            }
        }

        // Returns the minimum value in two cases:
        // 1. The given value is less than the minimum value, so the next match is the minimum value.
        // 2. The given value is greater than the maximum value, so the next match is the minimum value of the next
        // cycle.
        return minValue;
    }

    /**
     * Gets the minimum matching value for the given month. If 'L' is specified, this will return the actual last day of
     * the given month.
     *
     * @param month      The month (1-based).
     * @param isLeapYear Whether it is a leap year.
     * @return The minimum matching value.
     */
    public int getMinValue(final int month, final boolean isLeapYear) {
        final int minValue = super.getMinValue();
        if (LAST_DAY == minValue) {
            // If the user specified 'L', the minimum value is the actual last day of the month.
            return getLastDay(month, isLeapYear);
        }
        return minValue;
    }

    /**
     * Checks if the value matches the last day of the month. This is true if the expression included 'L' (represented
     * by 32) and the value is the actual last day of the given month.
     *
     * @param value   The day value to check.
     * @param lastDay The actual last day of the current month.
     * @return {@code true} if it's a match for the last day, {@code false} otherwise.
     */
    private boolean matchLastDay(final int value, final int lastDay) {
        // The value > 27 is an optimization.
        return value > 27 && test(LAST_DAY) && value == lastDay;
    }

}
