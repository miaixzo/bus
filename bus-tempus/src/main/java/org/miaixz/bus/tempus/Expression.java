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
package org.miaixz.bus.tempus;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.io.Serializable;
import java.text.ParseException;
import java.util.*;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * Provides a parser and evaluator for unix-like cron expressions. Cron expressions provide the ability to specify
 * complex time combinations.
 *
 * @author Kimi Liu
 */
public class Expression implements Serializable, Cloneable {

    @Serial
    private static final long serialVersionUID = 2558262501185L;

    /**
     * The maximum year value for cron expressions. Set to the current year plus 100.
     */
    public static final int MAX_YEAR = Calendar.getInstance().get(Calendar.YEAR) + 100;

    /**
     * Constant representing the second field index.
     */
    protected static final int SECOND = 0;

    /**
     * Constant representing the minute field index.
     */
    protected static final int MINUTE = 1;

    /**
     * Constant representing the hour field index.
     */
    protected static final int HOUR = 2;

    /**
     * Constant representing the day of month field index.
     */
    protected static final int DAY_OF_MONTH = 3;

    /**
     * Constant representing the month field index.
     */
    protected static final int MONTH = 4;

    /**
     * Constant representing the day of week field index.
     */
    protected static final int DAY_OF_WEEK = 5;

    /**
     * Constant representing the year field index.
     */
    protected static final int YEAR = 6;

    /**
     * Sentinel representing the wildcard ({@code *}) in a cron field.
     */
    protected static final int ALL_SPEC_INT = 99;

    /**
     * Sentinel representing an unspecified value ({@code ?}) in a cron field.
     */
    protected static final int NO_SPEC_INT = 98;

    /**
     * Integer wrapper for ALL_SPEC_INT.
     */
    protected static final Integer ALL_SPEC = ALL_SPEC_INT;

    /**
     * Integer wrapper for NO_SPEC_INT.
     */
    protected static final Integer NO_SPEC = NO_SPEC_INT;

    /**
     * Map of month name abbreviations to their numeric values.
     */
    protected static final Map<String, Integer> monthMap = new HashMap<>(20);

    /**
     * Map of day name abbreviations to their numeric values.
     */
    protected static final Map<String, Integer> dayMap = new HashMap<>(60);

    static {
        monthMap.put("JAN", 0);
        monthMap.put("FEB", 1);
        monthMap.put("MAR", 2);
        monthMap.put("APR", 3);
        monthMap.put("MAY", 4);
        monthMap.put("JUN", 5);
        monthMap.put("JUL", 6);
        monthMap.put("AUG", 7);
        monthMap.put("SEP", 8);
        monthMap.put("OCT", 9);
        monthMap.put("NOV", 10);
        monthMap.put("DEC", 11);

        dayMap.put("SUN", 1);
        dayMap.put("MON", 2);
        dayMap.put("TUE", 3);
        dayMap.put("WED", 4);
        dayMap.put("THU", 5);
        dayMap.put("FRI", 6);
        dayMap.put("SAT", 7);
    }

    /**
     * The original cron expression string.
     */
    private final String cronExpression;

    /**
     * Set of valid second values.
     */
    protected transient TreeSet<Integer> seconds;

    /**
     * Set of valid minute values.
     */
    protected transient TreeSet<Integer> minutes;

    /**
     * Set of valid hour values.
     */
    protected transient TreeSet<Integer> hours;

    /**
     * Set of valid day of month values.
     */
    protected transient TreeSet<Integer> daysOfMonth;

    /**
     * Set of valid month values.
     */
    protected transient TreeSet<Integer> months;

    /**
     * Set of valid day of week values.
     */
    protected transient TreeSet<Integer> daysOfWeek;

    /**
     * Set of valid year values.
     */
    protected transient TreeSet<Integer> years;

    /**
     * Flag indicating if the last day of week should be used.
     */
    protected transient boolean lastdayOfWeek = false;

    /**
     * The Nth day of week (e.g., 3rd Friday).
     */
    protected transient int nthdayOfWeek = 0;

    /**
     * Flag indicating if the last day of month should be used.
     */
    protected transient boolean lastdayOfMonth = false;

    /**
     * Flag indicating if the nearest weekday should be used.
     */
    protected transient boolean nearestWeekday = false;

    /**
     * Offset from the last day of month.
     */
    protected transient int lastdayOffset = 0;

    /**
     * Flag indicating if the expression has been parsed.
     */
    protected transient boolean expressionParsed = false;

    /**
     * The time zone for this cron expression.
     */
    private TimeZone timeZone = null;

    /**
     * Constructs a new {@code CronExpression} based on the specified parameter.
     *
     * @param cronExpression String representation of the cron expression the new object should represent
     * @throws ParseException if the string expression cannot be parsed into a valid {@code CronExpression}
     */
    public Expression(String cronExpression) throws ParseException {
        if (null == cronExpression) {
            throw new IllegalArgumentException("cronExpression cannot be null");
        }

        this.cronExpression = StringKit.toUpperCase(cronExpression, Locale.US);

        buildExpression(this.cronExpression);
    }

    /**
     * Constructs a new {@code CronExpression} as a copy of an existing instance.
     *
     * @param expression The existing cron expression to be copied
     */
    public Expression(Expression expression) {
        this.cronExpression = expression.getCronExpression();
        try {
            buildExpression(cronExpression);
        } catch (ParseException ex) {
            throw new AssertionError();
        }
        if (null != expression.getTimeZone()) {
            setTimeZone((TimeZone) expression.getTimeZone().clone());
        }
    }

    /**
     * Indicates whether the specified cron expression can be parsed into a valid cron expression.
     *
     * @param cronExpression the expression to evaluate
     * @return a boolean indicating whether the given expression is a valid cron expression
     */
    public static boolean isValidExpression(String cronExpression) {

        try {
            new Expression(cronExpression);
        } catch (ParseException pe) {
            return false;
        }

        return true;
    }

    /**
     * Validates that the given cron expression is valid by attempting to parse it.
     *
     * @param cronExpression the cron expression to validate
     * @throws ParseException if the cron expression is invalid
     */
    public static void validateExpression(String cronExpression) throws ParseException {

        new Expression(cronExpression);
    }

    /**
     * Indicates whether the given date satisfies the cron expression. Note that milliseconds are ignored, so two dates
     * in the same second but different milliseconds will have the same result.
     *
     * @param date the date to evaluate
     * @return a boolean indicating whether the given date satisfies the cron expression
     */
    public boolean isSatisfiedBy(Date date) {
        Calendar testDateCal = Calendar.getInstance(getTimeZone());
        testDateCal.setTime(date);
        testDateCal.set(Calendar.MILLISECOND, 0);
        Date originalDate = testDateCal.getTime();

        testDateCal.add(Calendar.SECOND, -1);

        Date timeAfter = getTimeAfter(testDateCal.getTime());

        return ((null != timeAfter) && (timeAfter.equals(originalDate)));
    }

    /**
     * Returns the next valid time after the given date that satisfies the cron expression.
     *
     * @param date the date to start searching from
     * @return the next valid date after the given date, or {@code null} if no valid time exists
     */
    public Date getNextValidTimeAfter(Date date) {
        return getTimeAfter(date);
    }

    /**
     * Returns the next invalid time after the given date. This is the first time that does NOT satisfy the cron
     * expression.
     *
     * @param date the date to start searching from
     * @return the next invalid date after the given date
     */
    public Date getNextInvalidTimeAfter(Date date) {
        long difference = 1000;

        Calendar adjustCal = Calendar.getInstance(getTimeZone());
        adjustCal.setTime(date);
        adjustCal.set(Calendar.MILLISECOND, 0);
        Date lastDate = adjustCal.getTime();
        Date newDate;
        while (difference == 1000) {
            newDate = getTimeAfter(lastDate);
            if (null == newDate)
                break;

            difference = newDate.getTime() - lastDate.getTime();

            if (difference == 1000) {
                lastDate = newDate;
            }
        }

        return new Date(lastDate.getTime() + 1000);
    }

    /**
     * Returns the time zone for this cron expression. If no time zone has been set, returns the default time zone.
     *
     * @return the time zone for this cron expression
     */
    public TimeZone getTimeZone() {
        if (null == timeZone) {
            timeZone = TimeZone.getDefault();
        }

        return timeZone;
    }

    /**
     * Sets the time zone for this cron expression.
     *
     * @param timeZone the time zone to set
     */
    public void setTimeZone(TimeZone timeZone) {
        this.timeZone = timeZone;
    }

    /**
     * Returns the string representation of the cron expression.
     *
     * @return the cron expression string
     */
    @Override
    public String toString() {
        return cronExpression;
    }

    /**
     * Parses and stores all fields of the cron expression.
     *
     * @param expression cron expression
     * @throws ParseException if the expression cannot be parsed
     */
    protected void buildExpression(String expression) throws ParseException {
        expressionParsed = true;

        try {

            if (null == seconds) {
                seconds = new TreeSet<>();
            }
            if (null == minutes) {
                minutes = new TreeSet<>();
            }
            if (null == hours) {
                hours = new TreeSet<>();
            }
            if (null == daysOfMonth) {
                daysOfMonth = new TreeSet<>();
            }
            if (null == months) {
                months = new TreeSet<>();
            }
            if (null == daysOfWeek) {
                daysOfWeek = new TreeSet<>();
            }
            if (null == years) {
                years = new TreeSet<>();
            }

            int exprOn = SECOND;

            StringTokenizer exprsTok = new StringTokenizer(expression, " \t", false);

            while (exprsTok.hasMoreTokens() && exprOn <= YEAR) {
                String expr = exprsTok.nextToken().trim();

                // throw an exception if L is used with other days of the month
                if (exprOn == DAY_OF_MONTH && expr.indexOf(Symbol.C_L) != -1 && expr.length() > 1
                        && expr.contains(Symbol.COMMA)) {
                    throw new ParseException(
                            "Support for specifying 'L' and 'LW' with other days of the month is not implemented", -1);
                }
                // throw an exception if L is used with other days of the week
                if (exprOn == DAY_OF_WEEK && expr.indexOf(Symbol.C_L) != -1 && expr.length() > 1
                        && expr.contains(Symbol.COMMA)) {
                    throw new ParseException(
                            "Support for specifying 'L' with other days of the week is not implemented", -1);
                }
                if (exprOn == DAY_OF_WEEK && expr.indexOf(Symbol.C_HASH) != -1
                        && expr.indexOf(Symbol.C_HASH, expr.indexOf(Symbol.C_HASH) + 1) != -1) {
                    throw new ParseException("Support for specifying multiple \"nth\" days is not implemented.", -1);
                }

                StringTokenizer vTok = new StringTokenizer(expr, Symbol.COMMA);
                while (vTok.hasMoreTokens()) {
                    String v = vTok.nextToken();
                    storeExpressionVals(0, v, exprOn);
                }

                exprOn++;
            }

            if (exprOn <= DAY_OF_WEEK) {
                throw new ParseException("Unexpected end of expression.", expression.length());
            }

            if (exprOn <= YEAR) {
                storeExpressionVals(0, Symbol.STAR, YEAR);
            }

            TreeSet<Integer> dow = getSet(DAY_OF_WEEK);
            TreeSet<Integer> dom = getSet(DAY_OF_MONTH);

            // Copying the logic from the UnsupportedOperationException below
            boolean dayOfMSpec = !dom.contains(NO_SPEC);
            boolean dayOfWSpec = !dow.contains(NO_SPEC);

            if (!dayOfMSpec || dayOfWSpec) {
                if (!dayOfWSpec || dayOfMSpec) {
                    throw new ParseException(
                            "Support for specifying both a day-of-week AND a day-of-month parameter is not implemented.",
                            0);
                }
            }
        } catch (ParseException pe) {
            throw pe;
        } catch (Exception e) {
            throw new ParseException("Illegal cron expression format (" + e + Symbol.PARENTHESE_RIGHT, 0);
        }
    }

    /**
     * Stores the next parsed expression value for the supplied cron field type.
     *
     * @param pos  current parse position
     * @param s    expression segment
     * @param type cron field type
     * @return next parse position
     * @throws ParseException if the value cannot be parsed
     */
    protected int storeExpressionVals(int pos, String s, int type) throws ParseException {

        int incr = 0;
        int i = skipWhiteSpace(pos, s);
        if (i >= s.length()) {
            return i;
        }
        char c = s.charAt(i);
        if ((c >= 'A') && (c <= 'Z') && (!s.equals(Symbol.L)) && (!s.equals("LW")) && (!s.matches("^L-[0-9]*[W]?"))) {
            String sub = s.substring(i, i + 3);
            int sval = -1;
            int eval = -1;
            if (type == MONTH) {
                sval = getMonthNumber(sub) + 1;
                if (sval <= 0) {
                    throw new ParseException("Invalid Month value: '" + sub + Symbol.SINGLE_QUOTE, i);
                }
                if (s.length() > i + 3) {
                    c = s.charAt(i + 3);
                    if (c == Symbol.C_MINUS) {
                        i += 4;
                        sub = s.substring(i, i + 3);
                        eval = getMonthNumber(sub) + 1;
                        if (eval <= 0) {
                            throw new ParseException("Invalid Month value: '" + sub + Symbol.SINGLE_QUOTE, i);
                        }
                    }
                }
            } else if (type == DAY_OF_WEEK) {
                sval = getDayOfWeekNumber(sub);
                if (sval < 0) {
                    throw new ParseException("Invalid Day-of-Week value: '" + sub + Symbol.SINGLE_QUOTE, i);
                }
                if (s.length() > i + 3) {
                    c = s.charAt(i + 3);
                    if (c == Symbol.C_MINUS) {
                        i += 4;
                        sub = s.substring(i, i + 3);
                        eval = getDayOfWeekNumber(sub);
                        if (eval < 0) {
                            throw new ParseException("Invalid Day-of-Week value: '" + sub + Symbol.SINGLE_QUOTE, i);
                        }
                    } else if (c == Symbol.C_HASH) {
                        try {
                            i += 4;
                            nthdayOfWeek = Integer.parseInt(s.substring(i));
                            if (nthdayOfWeek < 1 || nthdayOfWeek > 5) {
                                throw new Exception();
                            }
                        } catch (Exception e) {
                            throw new ParseException("A numeric value between 1 and 5 must follow the '#' option", i);
                        }
                    } else if (c == Symbol.C_L) {
                        lastdayOfWeek = true;
                        i++;
                    }
                }

            } else {
                throw new ParseException("Illegal characters for this position: '" + sub + Symbol.SINGLE_QUOTE, i);
            }
            if (eval != -1) {
                incr = 1;
            }
            addToSet(sval, eval, incr, type);
            return (i + 3);
        }

        if (c == Symbol.C_QUESTION_MARK) {
            i++;
            if ((i + 1) < s.length() && (s.charAt(i) != Symbol.C_SPACE && s.charAt(i + 1) != Symbol.C_HT)) {
                throw new ParseException("Illegal character after '?': " + s.charAt(i), i);
            }
            if (type != DAY_OF_WEEK && type != DAY_OF_MONTH) {
                throw new ParseException("'?' can only be specified for Day-of-Month or Day-of-Week.", i);
            }
            if (type == DAY_OF_WEEK && !lastdayOfMonth) {
                int val = daysOfMonth.last();
                if (val == NO_SPEC_INT) {
                    throw new ParseException("'?' can only be specified for Day-of-Month -OR- Day-of-Week.", i);
                }
            }

            addToSet(NO_SPEC_INT, -1, 0, type);
            return i;
        }

        if (c == Symbol.C_STAR || c == Symbol.C_SLASH) {
            if (c == Symbol.C_STAR && (i + 1) >= s.length()) {
                addToSet(ALL_SPEC_INT, -1, incr, type);
                return i + 1;
            } else if (c == Symbol.C_SLASH
                    && ((i + 1) >= s.length() || s.charAt(i + 1) == Symbol.C_SPACE || s.charAt(i + 1) == Symbol.C_HT)) {
                throw new ParseException("'/' must be followed by an integer.", i);
            } else if (c == Symbol.C_STAR) {
                i++;
            }
            c = s.charAt(i);
            if (c == Symbol.C_SLASH) { // is an increment specified?
                i++;
                if (i >= s.length()) {
                    throw new ParseException("Unexpected end of string.", i);
                }

                incr = getNumericValue(s, i);

                i++;
                if (incr > 10) {
                    i++;
                }
                checkIncrementRange(incr, type, i);
            } else {
                incr = 1;
            }

            addToSet(ALL_SPEC_INT, -1, incr, type);
            return i;
        } else if (c == Symbol.C_L) {
            i++;
            if (type == DAY_OF_MONTH) {
                lastdayOfMonth = true;
            }
            if (type == DAY_OF_WEEK) {
                addToSet(7, 7, 0, type);
            }
            if (type == DAY_OF_MONTH && s.length() > i) {
                c = s.charAt(i);
                if (c == Symbol.C_MINUS) {
                    ValueSet vs = getValue(0, s, i + 1);
                    lastdayOffset = vs.value;
                    if (lastdayOffset > 30)
                        throw new ParseException("Offset from last day must be <= 30", i + 1);
                    i = vs.pos;
                }
                if (s.length() > i) {
                    c = s.charAt(i);
                    if (c == 'W') {
                        nearestWeekday = true;
                        i++;
                    }
                }
            }
            return i;
        } else if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
            int val = Integer.parseInt(String.valueOf(c));
            i++;
            if (i >= s.length()) {
                addToSet(val, -1, -1, type);
            } else {
                c = s.charAt(i);
                if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
                    ValueSet vs = getValue(val, s, i);
                    val = vs.value;
                    i = vs.pos;
                }
                i = checkNext(i, s, val, type);
                return i;
            }
        } else {
            throw new ParseException("Unexpected character: " + c, i);
        }

        return i;
    }

    /**
     * Verifies that an increment is valid for the selected cron field.
     *
     * @param incr   increment value
     * @param type   cron field type
     * @param idxPos source position used when reporting an invalid increment
     * @throws ParseException if the increment is outside the field range
     */
    private void checkIncrementRange(int incr, int type, int idxPos) throws ParseException {
        if (incr > 59 && (type == SECOND || type == MINUTE)) {
            throw new ParseException("Increment > 60 : " + incr, idxPos);
        } else if (incr > 23 && (type == HOUR)) {
            throw new ParseException("Increment > 24 : " + incr, idxPos);
        } else if (incr > 31 && (type == DAY_OF_MONTH)) {
            throw new ParseException("Increment > 31 : " + incr, idxPos);
        } else if (incr > 7 && (type == DAY_OF_WEEK)) {
            throw new ParseException("Increment > 7 : " + incr, idxPos);
        } else if (incr > 12 && (type == MONTH)) {
            throw new ParseException("Increment > 12 : " + incr, idxPos);
        }
    }

    /**
     * Checks the next modifier after a parsed numeric value.
     *
     * @param pos  current parse position
     * @param s    expression segment
     * @param val  parsed numeric value
     * @param type cron field type
     * @return next parse position
     * @throws ParseException if the modifier is invalid
     */
    protected int checkNext(int pos, String s, int val, int type) throws ParseException {

        int end = -1;
        int i = pos;

        if (i >= s.length()) {
            addToSet(val, end, -1, type);
            return i;
        }

        char c = s.charAt(pos);

        if (c == Symbol.C_L) {
            if (type == DAY_OF_WEEK) {
                if (val < 1 || val > 7)
                    throw new ParseException("Day-of-Week values must be between 1 and 7", -1);
                lastdayOfWeek = true;
            } else {
                throw new ParseException("'L' option is not valid here. (pos=" + i + Symbol.PARENTHESE_RIGHT, i);
            }
            TreeSet<Integer> set = getSet(type);
            set.add(val);
            i++;
            return i;
        }

        if (c == 'W') {
            if (type == DAY_OF_MONTH) {
                nearestWeekday = true;
            } else {
                throw new ParseException("'W' option is not valid here. (pos=" + i + Symbol.PARENTHESE_RIGHT, i);
            }
            if (val > 31)
                throw new ParseException(
                        "The 'W' option does not make sense with values larger than 31 (max number of days in a month)",
                        i);
            TreeSet<Integer> set = getSet(type);
            set.add(val);
            i++;
            return i;
        }

        if (c == Symbol.C_HASH) {
            if (type != DAY_OF_WEEK) {
                throw new ParseException("'#' option is not valid here. (pos=" + i + Symbol.PARENTHESE_RIGHT, i);
            }
            i++;
            try {
                nthdayOfWeek = Integer.parseInt(s.substring(i));
                if (nthdayOfWeek < 1 || nthdayOfWeek > 5) {
                    throw new Exception();
                }
            } catch (Exception e) {
                throw new ParseException("A numeric value between 1 and 5 must follow the '#' option", i);
            }

            TreeSet<Integer> set = getSet(type);
            set.add(val);
            i++;
            return i;
        }

        if (c == Symbol.C_MINUS) {
            i++;
            c = s.charAt(i);
            int v = Integer.parseInt(String.valueOf(c));
            end = v;
            i++;
            if (i >= s.length()) {
                addToSet(val, end, 1, type);
                return i;
            }
            c = s.charAt(i);
            if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
                ValueSet vs = getValue(v, s, i);
                end = vs.value;
                i = vs.pos;
            }
            if (i < s.length() && ((c = s.charAt(i)) == Symbol.C_SLASH)) {
                i++;
                c = s.charAt(i);
                int v2 = Integer.parseInt(String.valueOf(c));
                i++;
                if (i >= s.length()) {
                    addToSet(val, end, v2, type);
                    return i;
                }
                c = s.charAt(i);
                if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
                    ValueSet vs = getValue(v2, s, i);
                    int v3 = vs.value;
                    addToSet(val, end, v3, type);
                    i = vs.pos;
                    return i;
                } else {
                    addToSet(val, end, v2, type);
                    return i;
                }
            } else {
                addToSet(val, end, 1, type);
                return i;
            }
        }

        if (c == Symbol.C_SLASH) {
            if ((i + 1) >= s.length() || s.charAt(i + 1) == Symbol.C_SPACE || s.charAt(i + 1) == Symbol.C_HT) {
                throw new ParseException("'/' must be followed by an integer.", i);
            }

            i++;
            c = s.charAt(i);
            int v2 = Integer.parseInt(String.valueOf(c));
            i++;
            if (i >= s.length()) {
                checkIncrementRange(v2, type, i);
                addToSet(val, end, v2, type);
                return i;
            }
            c = s.charAt(i);
            if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
                ValueSet vs = getValue(v2, s, i);
                int v3 = vs.value;
                checkIncrementRange(v3, type, i);
                addToSet(val, end, v3, type);
                i = vs.pos;
                return i;
            } else {
                throw new ParseException("Unexpected character '" + c + "' after '/'", i);
            }
        }

        addToSet(val, end, 0, type);
        i++;
        return i;
    }

    /**
     * Returns the cron expression string.
     *
     * @return the cron expression string
     */
    public String getCronExpression() {
        return cronExpression;
    }

    /**
     * Returns a summary of the cron expression, showing all the values for each field.
     *
     * @return a string summary of the cron expression
     */
    public String getExpressionSummary() {
        StringBuilder buf = new StringBuilder();

        buf.append("seconds: ");
        buf.append(getExpressionSetSummary(seconds));
        buf.append(Symbol.LF);
        buf.append("minutes: ");
        buf.append(getExpressionSetSummary(minutes));
        buf.append(Symbol.LF);
        buf.append("hours: ");
        buf.append(getExpressionSetSummary(hours));
        buf.append(Symbol.LF);
        buf.append("daysOfMonth: ");
        buf.append(getExpressionSetSummary(daysOfMonth));
        buf.append(Symbol.LF);
        buf.append("months: ");
        buf.append(getExpressionSetSummary(months));
        buf.append(Symbol.LF);
        buf.append("daysOfWeek: ");
        buf.append(getExpressionSetSummary(daysOfWeek));
        buf.append(Symbol.LF);
        buf.append("lastdayOfWeek: ");
        buf.append(lastdayOfWeek);
        buf.append(Symbol.LF);
        buf.append("nearestWeekday: ");
        buf.append(nearestWeekday);
        buf.append(Symbol.LF);
        buf.append("NthDayOfWeek: ");
        buf.append(nthdayOfWeek);
        buf.append(Symbol.LF);
        buf.append("lastdayOfMonth: ");
        buf.append(lastdayOfMonth);
        buf.append(Symbol.LF);
        buf.append("years: ");
        buf.append(getExpressionSetSummary(years));
        buf.append(Symbol.LF);

        return buf.toString();
    }

    /**
     * Builds a summary string for one expression set.
     *
     * @param set expression values
     * @return summary string
     */
    protected String getExpressionSetSummary(Set<Integer> set) {

        if (set.contains(NO_SPEC)) {
            return Symbol.QUESTION_MARK;
        }
        if (set.contains(ALL_SPEC)) {
            return Symbol.STAR;
        }

        StringBuilder buf = new StringBuilder();

        Iterator<Integer> itr = set.iterator();
        boolean first = true;
        while (itr.hasNext()) {
            Integer iVal = itr.next();
            String val = iVal.toString();
            if (!first) {
                buf.append(Symbol.COMMA);
            }
            buf.append(val);
            first = false;
        }

        return buf.toString();
    }

    /**
     * Builds a summary string for one expression value list.
     *
     * @param list expression values
     * @return summary string
     */
    protected String getExpressionSetSummary(ArrayList<Integer> list) {

        if (list.contains(NO_SPEC)) {
            return Symbol.QUESTION_MARK;
        }
        if (list.contains(ALL_SPEC)) {
            return Symbol.STAR;
        }

        StringBuilder buf = new StringBuilder();

        Iterator<Integer> itr = list.iterator();
        boolean first = true;
        while (itr.hasNext()) {
            Integer iVal = itr.next();
            String val = iVal.toString();
            if (!first) {
                buf.append(Symbol.COMMA);
            }
            buf.append(val);
            first = false;
        }

        return buf.toString();
    }

    /**
     * Skips whitespace from the supplied index.
     *
     * @param i start index
     * @param s source string
     * @return first non-whitespace index
     */
    protected int skipWhiteSpace(int i, String s) {
        for (; i < s.length() && (s.charAt(i) == Symbol.C_SPACE || s.charAt(i) == Symbol.C_HT); i++) {
        }

        return i;
    }

    /**
     * Finds the next whitespace position from the supplied index.
     *
     * @param i start index
     * @param s source string
     * @return next whitespace index
     */
    protected int findNextWhiteSpace(int i, String s) {
        for (; i < s.length() && (s.charAt(i) != Symbol.C_SPACE || s.charAt(i) != Symbol.C_HT); i++) {
        }

        return i;
    }

    /**
     * Adds one parsed value or range to the field set.
     *
     * @param val  start value
     * @param end  end value
     * @param incr increment
     * @param type cron field type
     * @throws ParseException if the range is invalid
     */
    protected void addToSet(int val, int end, int incr, int type) throws ParseException {

        TreeSet<Integer> set = getSet(type);

        if (type == SECOND || type == MINUTE) {
            if ((val < 0 || val > 59 || end > 59) && (val != ALL_SPEC_INT)) {
                throw new ParseException("Minute and Second values must be between 0 and 59", -1);
            }
        } else if (type == HOUR) {
            if ((val < 0 || val > 23 || end > 23) && (val != ALL_SPEC_INT)) {
                throw new ParseException("Hour values must be between 0 and 23", -1);
            }
        } else if (type == DAY_OF_MONTH) {
            if ((val < 1 || val > 31 || end > 31) && (val != ALL_SPEC_INT) && (val != NO_SPEC_INT)) {
                throw new ParseException("Day of month values must be between 1 and 31", -1);
            }
        } else if (type == MONTH) {
            if ((val < 1 || val > 12 || end > 12) && (val != ALL_SPEC_INT)) {
                throw new ParseException("Month values must be between 1 and 12", -1);
            }
        } else if (type == DAY_OF_WEEK) {
            if ((val == 0 || val > 7 || end > 7) && (val != ALL_SPEC_INT) && (val != NO_SPEC_INT)) {
                throw new ParseException("Day-of-Week values must be between 1 and 7", -1);
            }
        }

        if ((incr == 0 || incr == -1) && val != ALL_SPEC_INT) {
            if (val != -1) {
                set.add(val);
            } else {
                set.add(NO_SPEC);
            }

            return;
        }

        int startAt = val;
        int stopAt = end;

        if (val == ALL_SPEC_INT && incr <= 0) {
            incr = 1;
            set.add(ALL_SPEC); // put in a marker, but also fill values
        }

        if (type == SECOND || type == MINUTE) {
            if (stopAt == -1) {
                stopAt = 59;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 0;
            }
        } else if (type == HOUR) {
            if (stopAt == -1) {
                stopAt = 23;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 0;
            }
        } else if (type == DAY_OF_MONTH) {
            if (stopAt == -1) {
                stopAt = 31;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 1;
            }
        } else if (type == MONTH) {
            if (stopAt == -1) {
                stopAt = 12;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 1;
            }
        } else if (type == DAY_OF_WEEK) {
            if (stopAt == -1) {
                stopAt = 7;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 1;
            }
        } else if (type == YEAR) {
            if (stopAt == -1) {
                stopAt = MAX_YEAR;
            }
            if (startAt == -1 || startAt == ALL_SPEC_INT) {
                startAt = 1970;
            }
        }

        // if the end of the range is before the start, then we need to overflow into
        // the next day, month etc. This is done by adding the maximum amount for that
        // type, and using modulus max to determine the value being added.
        int max = -1;
        if (stopAt < startAt) {
            switch (type) {
                case SECOND:
                    max = 60;
                    break;

                case MINUTE:
                    max = 60;
                    break;

                case HOUR:
                    max = 24;
                    break;

                case MONTH:
                    max = 12;
                    break;

                case DAY_OF_WEEK:
                    max = 7;
                    break;

                case DAY_OF_MONTH:
                    max = 31;
                    break;

                case YEAR:
                    throw new IllegalArgumentException("Start year must be less than stop year");

                default:
                    throw new IllegalArgumentException("Unexpected type encountered");
            }
            stopAt += max;
        }

        for (int i = startAt; i <= stopAt; i += incr) {
            if (max == -1) {
                // ie: there's no max to overflow over
                set.add(i);
            } else {
                // take the modulus to get the real value
                int i2 = i % max;

                // 1-indexed ranges should not include 0, and should include their max
                if (i2 == 0 && (type == MONTH || type == DAY_OF_WEEK || type == DAY_OF_MONTH)) {
                    i2 = max;
                }

                set.add(i2);
            }
        }
    }

    /**
     * Returns the value set associated with a cron field type.
     *
     * @param type cron field type
     * @return mutable set that stores values for the field
     */
    TreeSet<Integer> getSet(int type) {
        switch (type) {
            case SECOND:
                return seconds;

            case MINUTE:
                return minutes;

            case HOUR:
                return hours;

            case DAY_OF_MONTH:
                return daysOfMonth;

            case MONTH:
                return months;

            case DAY_OF_WEEK:
                return daysOfWeek;

            case YEAR:
                return years;

            default:
                return null;
        }
    }

    /**
     * Parses a multi-digit value.
     *
     * @param v first digit
     * @param s source string
     * @param i current index
     * @return parsed value set
     */
    protected ValueSet getValue(int v, String s, int i) {
        char c = s.charAt(i);
        StringBuilder s1 = new StringBuilder(String.valueOf(v));
        while (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
            s1.append(c);
            i++;
            if (i >= s.length()) {
                break;
            }
            c = s.charAt(i);
        }
        ValueSet val = new ValueSet();

        val.pos = (i < s.length()) ? i : i + 1;
        val.value = Integer.parseInt(s1.toString());
        return val;
    }

    /**
     * Parses a numeric value beginning at the supplied index.
     *
     * @param s source string
     * @param i current index
     * @return parsed numeric value
     */
    protected int getNumericValue(String s, int i) {
        int endOfVal = findNextWhiteSpace(i, s);
        String val = s.substring(i, endOfVal);
        return Integer.parseInt(val);
    }

    /**
     * Resolves a month abbreviation to a numeric value.
     *
     * @param s month abbreviation
     * @return month number or {@code -1} when not found
     */
    protected int getMonthNumber(String s) {
        Integer integer = monthMap.get(s);

        if (null == integer) {
            return -1;
        }

        return integer;
    }

    /**
     * Resolves a day-of-week abbreviation to a numeric value.
     *
     * @param s day-of-week abbreviation
     * @return day-of-week number or {@code -1} when not found
     */
    protected int getDayOfWeekNumber(String s) {
        Integer integer = dayMap.get(s);

        if (null == integer) {
            return -1;
        }

        return integer;
    }

    /**
     * Returns the next valid time after the given date that satisfies the cron expression. This method computes the
     * time by iterating through the date fields until a valid match is found.
     *
     * @param afterTime the date to start searching from
     * @return the next valid date after the given date, or {@code null} if no valid time exists within the supported
     *         range
     */
    public Date getTimeAfter(Date afterTime) {

        // Computation is based on Gregorian year only.
        Calendar cl = new GregorianCalendar(getTimeZone());

        // move ahead one second, since we're computing the time *after* the
        // given time
        afterTime = new Date(afterTime.getTime() + 1000);
        // CronTrigger does not deal with milliseconds
        cl.setTime(afterTime);
        cl.set(Calendar.MILLISECOND, 0);

        boolean gotOne = false;
        // loop until we've computed the next time, or we've past the endTime
        while (!gotOne) {
            if (cl.get(Calendar.YEAR) > 2999) { // prevent endless loop...
                return null;
            }

            SortedSet<Integer> st;
            int t = 0;

            int sec = cl.get(Calendar.SECOND);
            int min = cl.get(Calendar.MINUTE);

            // get second.................................................
            st = seconds.tailSet(sec);
            if (null != st && st.size() != 0) {
                sec = st.first();
            } else {
                sec = seconds.first();
                min++;
                cl.set(Calendar.MINUTE, min);
            }
            cl.set(Calendar.SECOND, sec);

            min = cl.get(Calendar.MINUTE);
            int hr = cl.get(Calendar.HOUR_OF_DAY);
            t = -1;

            // get minute.................................................
            st = minutes.tailSet(min);
            if (null != st && st.size() != 0) {
                t = min;
                min = st.first();
            } else {
                min = minutes.first();
                hr++;
            }
            if (min != t) {
                cl.set(Calendar.SECOND, 0);
                cl.set(Calendar.MINUTE, min);
                setCalendarHour(cl, hr);
                continue;
            }
            cl.set(Calendar.MINUTE, min);

            hr = cl.get(Calendar.HOUR_OF_DAY);
            int day = cl.get(Calendar.DAY_OF_MONTH);
            t = -1;

            // get hour...................................................
            st = hours.tailSet(hr);
            if (null != st && st.size() != 0) {
                t = hr;
                hr = st.first();
            } else {
                hr = hours.first();
                day++;
            }
            if (hr != t) {
                cl.set(Calendar.SECOND, 0);
                cl.set(Calendar.MINUTE, 0);
                cl.set(Calendar.DAY_OF_MONTH, day);
                setCalendarHour(cl, hr);
                continue;
            }
            cl.set(Calendar.HOUR_OF_DAY, hr);

            day = cl.get(Calendar.DAY_OF_MONTH);
            int mon = cl.get(Calendar.MONTH) + 1;
            // '+ 1' because calendar is 0-based for this field, and we are
            // 1-based
            t = -1;
            int tmon = mon;

            // get day...................................................
            boolean dayOfMSpec = !daysOfMonth.contains(NO_SPEC);
            boolean dayOfWSpec = !daysOfWeek.contains(NO_SPEC);
            if (dayOfMSpec && !dayOfWSpec) { // get day by day of month rule
                st = daysOfMonth.tailSet(day);
                if (lastdayOfMonth) {
                    if (!nearestWeekday) {
                        t = day;
                        day = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));
                        day -= lastdayOffset;
                        if (t > day) {
                            mon++;
                            if (mon > 12) {
                                mon = 1;
                                tmon = 3333; // ensure test of mon != tmon further below fails
                                cl.add(Calendar.YEAR, 1);
                            }
                            day = 1;
                        }
                    } else {
                        t = day;
                        day = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));
                        day -= lastdayOffset;

                        Calendar tcal = Calendar.getInstance(getTimeZone());
                        tcal.set(Calendar.SECOND, 0);
                        tcal.set(Calendar.MINUTE, 0);
                        tcal.set(Calendar.HOUR_OF_DAY, 0);
                        tcal.set(Calendar.DAY_OF_MONTH, day);
                        tcal.set(Calendar.MONTH, mon - 1);
                        tcal.set(Calendar.YEAR, cl.get(Calendar.YEAR));

                        int ldom = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));
                        int dow = tcal.get(Calendar.DAY_OF_WEEK);

                        if (dow == Calendar.SATURDAY && day == 1) {
                            day += 2;
                        } else if (dow == Calendar.SATURDAY) {
                            day -= 1;
                        } else if (dow == Calendar.SUNDAY && day == ldom) {
                            day -= 2;
                        } else if (dow == Calendar.SUNDAY) {
                            day += 1;
                        }

                        tcal.set(Calendar.SECOND, sec);
                        tcal.set(Calendar.MINUTE, min);
                        tcal.set(Calendar.HOUR_OF_DAY, hr);
                        tcal.set(Calendar.DAY_OF_MONTH, day);
                        tcal.set(Calendar.MONTH, mon - 1);
                        Date nTime = tcal.getTime();
                        if (nTime.before(afterTime)) {
                            day = 1;
                            mon++;
                        }
                    }
                } else if (nearestWeekday) {
                    t = day;
                    day = daysOfMonth.first();

                    Calendar tcal = Calendar.getInstance(getTimeZone());
                    tcal.set(Calendar.SECOND, 0);
                    tcal.set(Calendar.MINUTE, 0);
                    tcal.set(Calendar.HOUR_OF_DAY, 0);
                    tcal.set(Calendar.DAY_OF_MONTH, day);
                    tcal.set(Calendar.MONTH, mon - 1);
                    tcal.set(Calendar.YEAR, cl.get(Calendar.YEAR));

                    int ldom = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));
                    int dow = tcal.get(Calendar.DAY_OF_WEEK);

                    if (dow == Calendar.SATURDAY && day == 1) {
                        day += 2;
                    } else if (dow == Calendar.SATURDAY) {
                        day -= 1;
                    } else if (dow == Calendar.SUNDAY && day == ldom) {
                        day -= 2;
                    } else if (dow == Calendar.SUNDAY) {
                        day += 1;
                    }

                    tcal.set(Calendar.SECOND, sec);
                    tcal.set(Calendar.MINUTE, min);
                    tcal.set(Calendar.HOUR_OF_DAY, hr);
                    tcal.set(Calendar.DAY_OF_MONTH, day);
                    tcal.set(Calendar.MONTH, mon - 1);
                    Date nTime = tcal.getTime();
                    if (nTime.before(afterTime)) {
                        day = daysOfMonth.first();
                        mon++;
                    }
                } else if (null != st && st.size() != 0) {
                    t = day;
                    day = st.first();
                    // make sure we don't over-run a short month, such as february
                    int lastDay = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));
                    if (day > lastDay) {
                        day = daysOfMonth.first();
                        mon++;
                    }
                } else {
                    day = daysOfMonth.first();
                    mon++;
                }

                if (day != t || mon != tmon) {
                    cl.set(Calendar.SECOND, 0);
                    cl.set(Calendar.MINUTE, 0);
                    cl.set(Calendar.HOUR_OF_DAY, 0);
                    cl.set(Calendar.DAY_OF_MONTH, day);
                    cl.set(Calendar.MONTH, mon - 1);
                    // '- 1' because calendar is 0-based for this field, and we
                    // are 1-based
                    continue;
                }
            } else if (dayOfWSpec && !dayOfMSpec) { // get day by day of week rule
                if (lastdayOfWeek) { // are we looking for the last XXX day of
                    // the month?
                    int dow = daysOfWeek.first(); // desired
                    // d-o-w
                    int cDow = cl.get(Calendar.DAY_OF_WEEK); // current d-o-w
                    int daysToAdd = 0;
                    if (cDow < dow) {
                        daysToAdd = dow - cDow;
                    }
                    if (cDow > dow) {
                        daysToAdd = dow + (7 - cDow);
                    }

                    int lDay = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));

                    if (day + daysToAdd > lDay) { // did we already miss the
                        // last one?
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, 1);
                        cl.set(Calendar.MONTH, mon);
                        // no '- 1' here because we are promoting the month
                        continue;
                    }

                    // find date of last occurrence of this day in this month...
                    while ((day + daysToAdd + 7) <= lDay) {
                        daysToAdd += 7;
                    }

                    day += daysToAdd;

                    if (daysToAdd > 0) {
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, day);
                        cl.set(Calendar.MONTH, mon - 1);
                        // '- 1' here because we are not promoting the month
                        continue;
                    }

                } else if (nthdayOfWeek != 0) {
                    // are we looking for the Nth XXX day in the month?
                    int dow = daysOfWeek.first(); // desired
                    // d-o-w
                    int cDow = cl.get(Calendar.DAY_OF_WEEK); // current d-o-w
                    int daysToAdd = 0;
                    if (cDow < dow) {
                        daysToAdd = dow - cDow;
                    } else if (cDow > dow) {
                        daysToAdd = dow + (7 - cDow);
                    }

                    boolean dayShifted = daysToAdd > 0;

                    day += daysToAdd;
                    int weekOfMonth = day / 7;
                    if (day % 7 > 0) {
                        weekOfMonth++;
                    }

                    daysToAdd = (nthdayOfWeek - weekOfMonth) * 7;
                    day += daysToAdd;
                    if (daysToAdd < 0 || day > getLastDayOfMonth(mon, cl.get(Calendar.YEAR))) {
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, 1);
                        cl.set(Calendar.MONTH, mon);
                        // no '- 1' here because we are promoting the month
                        continue;
                    } else if (daysToAdd > 0 || dayShifted) {
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, day);
                        cl.set(Calendar.MONTH, mon - 1);
                        // '- 1' here because we are NOT promoting the month
                        continue;
                    }
                } else {
                    int cDow = cl.get(Calendar.DAY_OF_WEEK); // current d-o-w
                    int dow = daysOfWeek.first(); // desired
                    // d-o-w
                    st = daysOfWeek.tailSet(cDow);
                    if (null != st && st.size() > 0) {
                        dow = st.first();
                    }

                    int daysToAdd = 0;
                    if (cDow < dow) {
                        daysToAdd = dow - cDow;
                    }
                    if (cDow > dow) {
                        daysToAdd = dow + (7 - cDow);
                    }

                    int lDay = getLastDayOfMonth(mon, cl.get(Calendar.YEAR));

                    if (day + daysToAdd > lDay) { // will we pass the end of
                        // the month?
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, 1);
                        cl.set(Calendar.MONTH, mon);
                        // no '- 1' here because we are promoting the month
                        continue;
                    } else if (daysToAdd > 0) { // are we swithing days?
                        cl.set(Calendar.SECOND, 0);
                        cl.set(Calendar.MINUTE, 0);
                        cl.set(Calendar.HOUR_OF_DAY, 0);
                        cl.set(Calendar.DAY_OF_MONTH, day + daysToAdd);
                        cl.set(Calendar.MONTH, mon - 1);
                        // '- 1' because calendar is 0-based for this field,
                        // and we are 1-based
                        continue;
                    }
                }
            } else { // dayOfWSpec && !dayOfMSpec
                throw new UnsupportedOperationException(
                        "Support for specifying both a day-of-week AND a day-of-month parameter is not implemented.");
            }
            cl.set(Calendar.DAY_OF_MONTH, day);

            mon = cl.get(Calendar.MONTH) + 1;
            // '+ 1' because calendar is 0-based for this field, and we are
            // 1-based
            int year = cl.get(Calendar.YEAR);
            t = -1;

            // test for expressions that never generate a valid fire date,
            // but keep looping...
            if (year > MAX_YEAR) {
                return null;
            }

            // get month...................................................
            st = months.tailSet(mon);
            if (null != st && st.size() != 0) {
                t = mon;
                mon = st.first();
            } else {
                mon = months.first();
                year++;
            }
            if (mon != t) {
                cl.set(Calendar.SECOND, 0);
                cl.set(Calendar.MINUTE, 0);
                cl.set(Calendar.HOUR_OF_DAY, 0);
                cl.set(Calendar.DAY_OF_MONTH, 1);
                cl.set(Calendar.MONTH, mon - 1);
                // '- 1' because calendar is 0-based for this field, and we are
                // 1-based
                cl.set(Calendar.YEAR, year);
                continue;
            }
            cl.set(Calendar.MONTH, mon - 1);
            // '- 1' because calendar is 0-based for this field, and we are
            // 1-based

            year = cl.get(Calendar.YEAR);
            t = -1;

            // get year...................................................
            st = years.tailSet(year);
            if (null != st && st.size() != 0) {
                t = year;
                year = st.first();
            } else {
                return null; // ran out of years...
            }

            if (year != t) {
                cl.set(Calendar.SECOND, 0);
                cl.set(Calendar.MINUTE, 0);
                cl.set(Calendar.HOUR_OF_DAY, 0);
                cl.set(Calendar.DAY_OF_MONTH, 1);
                cl.set(Calendar.MONTH, 0);
                // '- 1' because calendar is 0-based for this field, and we are
                // 1-based
                cl.set(Calendar.YEAR, year);
                continue;
            }
            cl.set(Calendar.YEAR, year);

            gotOne = true;
        } // while( !done )

        return cl.getTime();
    }

    /**
     * Advance the calendar to the particular hour paying particular attention to daylight saving problems.
     *
     * @param cal  the calendar to operate on
     * @param hour the hour to set
     */
    protected void setCalendarHour(Calendar cal, int hour) {
        cal.set(Calendar.HOUR_OF_DAY, hour);
        if (cal.get(Calendar.HOUR_OF_DAY) != hour && hour != 24) {
            cal.set(Calendar.HOUR_OF_DAY, hour + 1);
        }
    }

    /**
     * NOT YET IMPLEMENTED: Returns the time before the given time that the <code>CronExpression</code> matches.
     *
     * @param endTime end time
     * @return date
     */
    public Date getTimeBefore(Date endTime) {
        return null;
    }

    /**
     * NOT YET IMPLEMENTED: Returns the final time that the <code>CronExpression</code> will match.
     *
     * @return time
     */
    public Date getFinalFireTime() {
        return null;
    }

    /**
     * Returns the last day for the supplied month and year.
     *
     * @param monthNum month number
     * @param year     year
     * @return last day of the month
     */
    protected int getLastDayOfMonth(int monthNum, int year) {

        switch (monthNum) {
            case 1:
                return 31;

            case 2:
                return (DateKit.isLeapYear(year)) ? 29 : 28;

            case 3:
                return 31;

            case 4:
                return 30;

            case 5:
                return 31;

            case 6:
                return 30;

            case 7:
                return 31;

            case 8:
                return 31;

            case 9:
                return 30;

            case 10:
                return 31;

            case 11:
                return 30;

            case 12:
                return 31;

            default:
                throw new IllegalArgumentException("Illegal month number: " + monthNum);
        }
    }

    /**
     * Restores transient parsed state after deserialization.
     *
     * @param stream object input stream
     * @throws java.io.IOException    if reading fails
     * @throws ClassNotFoundException if a serialized class cannot be found
     */
    private void readObject(ObjectInputStream stream) throws IOException, ClassNotFoundException {

        stream.defaultReadObject();
        try {
            buildExpression(cronExpression);
        } catch (Exception ignore) {
        }
    }

    /**
     * Internal data structure for holding parsed values and positions during expression parsing.
     * <p>
     * This class is used to store intermediate results when parsing numeric values from cron expression strings,
     * tracking both the parsed value and the current position in the string.
     * </p>
     *
     * @author Kimi Liu
     */
    class ValueSet {

        /**
         * The value parsed from the expression string.
         */
        public int value;

        /**
         * The current position in the expression string.
         */
        public int pos;

    }

}
