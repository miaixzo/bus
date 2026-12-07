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

import java.time.temporal.Temporal;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;

import org.miaixz.bus.image.Format;

/**
 * Parsing and formatting strategies for DICOM date, date-time and time value representations.
 *
 * @author Kimi Liu
 */
enum TemporalType {

    /**
     * The da value.
     */
    DA {

        /**
         * Parses the string into a temporal value.
         *
         * @param s         the string value
         * @param precision the date precision
         * @return the parsed temporal value
         */
        @Override
        public Temporal parseTemporal(String s, DatePrecision precision) {
            precision.lastField = Calendar.DAY_OF_MONTH;
            return Format.parseLocalDA(s);
        }

        /**
         * Parses the string into a date.
         *
         * @param tz        the time zone
         * @param s         the string value
         * @param ceil      whether to round up
         * @param precision the date precision
         * @return the parsed date
         */
        @Override
        public Date parse(TimeZone tz, String s, boolean ceil, DatePrecision precision) {
            precision.lastField = Calendar.DAY_OF_MONTH;
            return Format.parseDA(null, s, ceil);
        }

        /**
         * Formats the date according to this value type.
         *
         * @param tz        the time zone
         * @param date      the date
         * @param precision the date precision
         * @return the formatted date
         */
        @Override
        public String format(TimeZone tz, Date date, DatePrecision precision) {
            return Format.formatDA(tz, date);
        }

    },
    /**
     * The dt value.
     */
    DT {

        /**
         * Parses a DICOM date-time value into a temporal representation.
         *
         * @param s         DICOM date-time text to parse
         * @param precision precision populated while parsing the date-time value
         * @return parsed temporal value
         */
        public Temporal parseTemporal(String s, DatePrecision precision) {
            return Format.parseTemporalDT(s, precision);
        }

        /**
         * Parses the string into a date.
         *
         * @param tz        the time zone
         * @param s         the string value
         * @param ceil      whether to round up
         * @param precision the date precision
         * @return the parsed date
         */
        @Override
        public Date parse(TimeZone tz, String s, boolean ceil, DatePrecision precision) {
            return Format.parseDT(tz, s, ceil, precision);
        }

        /**
         * Formats the date according to this value type.
         *
         * @param tz        the time zone
         * @param date      the date
         * @param precision the date precision
         * @return the formatted date
         */
        @Override
        public String format(TimeZone tz, Date date, DatePrecision precision) {
            return Format.formatDT(tz, date, precision);
        }

    },
    /**
     * The tm value.
     */
    TM {

        /**
         * Parses the string into a temporal value.
         *
         * @param s         the string value
         * @param precision the date precision
         * @return the parsed temporal value
         */
        @Override
        public Temporal parseTemporal(String s, DatePrecision precision) {
            return Format.parseLocalTM(s, precision);
        }

        /**
         * Parses the string into a date.
         *
         * @param tz        the time zone
         * @param s         the string value
         * @param ceil      whether to round up
         * @param precision the date precision
         * @return the parsed date
         */
        @Override
        public Date parse(TimeZone tz, String s, boolean ceil, DatePrecision precision) {
            return Format.parseTM(null, s, ceil, precision);
        }

        /**
         * Formats the date according to this value type.
         *
         * @param tz        the time zone
         * @param date      the date
         * @param precision the date precision
         * @return the formatted date
         */
        @Override
        public String format(TimeZone tz, Date date, DatePrecision precision) {
            return Format.formatTM(tz, date, precision);
        }

    };

    /**
     * Parses the temporal.
     *
     * @param s         the s.
     * @param precision the precision.
     * @return the operation result.
     */
    public abstract Temporal parseTemporal(String s, DatePrecision precision);

    /**
     * Executes the parse operation.
     *
     * @param tz        the tz.
     * @param val       the val.
     * @param ceil      the ceil.
     * @param precision the precision.
     * @return the operation result.
     */
    public abstract Date parse(TimeZone tz, String val, boolean ceil, DatePrecision precision);

    /**
     * Executes the format operation.
     *
     * @param tz        the tz.
     * @param date      the date.
     * @param precision the precision.
     * @return the operation result.
     */
    public abstract String format(TimeZone tz, Date date, DatePrecision precision);

}
