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
package org.miaixz.bus.health.windows;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import com.sun.jna.platform.win32.COM.Wbemcli;
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiQuery;
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;
import com.sun.jna.platform.win32.PdhUtil;
import com.sun.jna.platform.win32.PdhUtil.PdhEnumObjectItems;
import com.sun.jna.platform.win32.PdhUtil.PdhException;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.logger.Logger;

/**
 * Enables queries of Performance Counters using wild cards to filter instances
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class PerfCounterWildcardQuery {

    /**
     * The PERF_DISABLE_ALL_ON_FAILURE constant.
     */
    private static final boolean PERF_DISABLE_ALL_ON_FAILURE = Builder
            .get(Builder._WINDOWS_PERF_DISABLE_ALL_ON_FAILURE, false);

    /**
     * Use a thread safe set to cache failed pdh queries.
     */
    private static final Set<String> FAILED_QUERY_CACHE = ConcurrentHashMap.newKeySet();

    /**
     * Keeps wildcard Windows performance-counter queries on the static API.
     */
    public PerfCounterWildcardQuery() {
        // No initialization required.
    }

    /**
     * Query the a Performance Counter using PDH, with WMI backup on failure, for values corresponding to the property
     * enum.
     *
     * @param <T>          The enum type of {@code propertyEnum}
     * @param propertyEnum An enum which implements {@link PerfCounterQuery.PdhCounterProperty} and contains the WMI
     *                     field (Enum value) and PDH Counter string (instance and counter)
     * @param perfObject   The PDH object for this counter; all counters on this object will be refreshed at the same
     *                     time
     * @param perfWmiClass The WMI PerfData_RawData_* class corresponding to the PDH object
     * @return A pair containing a list of instances and an {@link EnumMap} of the corresponding values indexed by
     *         {@code propertyEnum} on success, or an empty list and empty map if both PDH and WMI queries failed.
     */
    public static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryInstancesAndValues(
            Class<T> propertyEnum,
            String perfObject,
            String perfWmiClass) {
        return queryInstancesAndValues(propertyEnum, perfObject, perfWmiClass, null);
    }

    /**
     * Query the a Performance Counter using PDH, with WMI backup on failure, for values corresponding to the property
     * enum.
     *
     * @param <T>          The enum type of {@code propertyEnum}
     * @param propertyEnum An enum which implements {@link PerfCounterQuery.PdhCounterProperty} and contains the WMI
     *                     field (Enum value) and PDH Counter string (instance and counter)
     * @param perfObject   The PDH object for this counter; all counters on this object will be refreshed at the same
     *                     time
     * @param perfWmiClass The WMI PerfData_RawData_* class corresponding to the PDH object
     * @param customFilter a custom instance filter to use. If null or blank, uses the non-null filter from the first
     *                     element of the property enum
     * @return A pair containing a list of instances and an {@link EnumMap} of the corresponding values indexed by
     *         {@code propertyEnum} on success, or an empty list and empty map if both PDH and WMI queries failed.
     */
    public static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryInstancesAndValues(
            Class<T> propertyEnum,
            String perfObject,
            String perfWmiClass,
            String customFilter) {
        if (FAILED_QUERY_CACHE.isEmpty()
                || (!PERF_DISABLE_ALL_ON_FAILURE && !FAILED_QUERY_CACHE.contains(perfObject))) {
            Pair<List<String>, Map<T, List<Long>>> instancesAndValuesMap = queryInstancesAndValuesFromPDH(
                    propertyEnum,
                    perfObject,
                    customFilter);
            if (!instancesAndValuesMap.getLeft().isEmpty()) {
                return instancesAndValuesMap;
            }
            // If we are here, query returned no results
            if (StringKit.isBlank(customFilter)) {
                if (PERF_DISABLE_ALL_ON_FAILURE) {
                    Logger.info(false, "Health", "Disabling further attempts to query performance counters.");
                } else {
                    Logger.info(false, "Health", "Disabling further attempts to query {}.", perfObject);
                }
                FAILED_QUERY_CACHE.add(perfObject);
            }
        }
        return queryInstancesAndValuesFromWMI(propertyEnum, perfWmiClass);
    }

    /**
     * Query the a Performance Counter using PDH for values corresponding to the property enum.
     *
     * @param <T>          The enum type of {@code propertyEnum}
     * @param propertyEnum An enum which implements {@link PerfCounterQuery.PdhCounterProperty} and contains the WMI
     *                     field (Enum value) and PDH Counter string (instance and counter)
     * @param perfObject   The PDH object for this counter; all counters on this object will be refreshed at the same
     *                     time
     * @return An pair containing a list of instances and an {@link EnumMap} of the corresponding values indexed by
     *         {@code propertyEnum} on success, or an empty list and empty map if the PDH query failed.
     * @throws NullPointerException if {@code propertyEnum} or the selected instance filter is null
     */
    public static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryInstancesAndValuesFromPDH(
            Class<T> propertyEnum,
            String perfObject) {
        return queryInstancesAndValuesFromPDH(propertyEnum, perfObject, null);
    }

    /**
     * Query the a Performance Counter using PDH for values corresponding to the property enum.
     *
     * @param <T>          The enum type of {@code propertyEnum}
     * @param propertyEnum An enum which implements {@link PerfCounterQuery.PdhCounterProperty} and contains the WMI
     *                     field (Enum value) and PDH Counter string (instance and counter)
     * @param perfObject   The PDH object for this counter; all counters on this object will be refreshed at the same
     *                     time
     * @param customFilter a custom instance filter to use. If null or blank, uses the non-null filter from the first
     *                     element of the property enum
     * @return An pair containing a list of instances and an {@link EnumMap} of the corresponding values indexed by
     *         {@code propertyEnum} on success, or an empty list and empty map if the PDH query failed.
     * @throws NullPointerException if {@code propertyEnum} or the selected instance filter is null
     */
    public static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryInstancesAndValuesFromPDH(
            Class<T> propertyEnum,
            String perfObject,
            String customFilter) {
        T[] props = propertyEnum.getEnumConstants();
        if (props.length < 2) {
            throw new IllegalArgumentException("Enum " + propertyEnum.getName()
                    + " must have at least two elements, an instance filter and a counter.");
        }
        String filter = StringKit.isBlank(customFilter) ? ((PdhCounterWildcardProperty) props[0]).getCounter()
                : customFilter;
        Objects.requireNonNull(filter, "Instance filter must not be null");
        String instanceFilter = filter.toLowerCase(Locale.ROOT);
        Pair<List<String>, Map<T, List<Long>>> wildcard = queryCounterArrays(
                propertyEnum,
                props,
                perfObject,
                instanceFilter);
        if (wildcard != null) {
            return wildcard;
        }
        // Localize the perfObject using different variable for the EnumObjectItems
        // Will still use unlocalized perfObject for the query
        String perfObjectLocalized = PerfCounterQuery.localizeIfNeeded(perfObject, true);

        // Get list of instances
        PdhEnumObjectItems objectItems = null;
        try {
            objectItems = PdhUtil.PdhEnumObjectItems(null, null, perfObjectLocalized, 100);
        } catch (PdhException e) {
            Logger.warn(
                    false,
                    "Health",
                    "Failed to locate performance object for {} in the registry. Performance counters may be corrupt. {}",
                    perfObjectLocalized,
                    e.getClass().getSimpleName());
        }
        if (objectItems == null) {
            return Pair.of(Collections.emptyList(), Collections.emptyMap());
        }
        List<String> instances = objectItems.getInstances();
        // Filter out instances not matching filter
        instances.removeIf(i -> !Parsing.wildcardMatch(i.toLowerCase(Locale.ROOT), instanceFilter));
        EnumMap<T, List<Long>> valuesMap = new EnumMap<>(propertyEnum);
        try (PerfCounterQueryHandler pdhQueryHandler = new PerfCounterQueryHandler()) {
            // Set up the query and counter handles
            EnumMap<T, List<PerfDataKit.PerfCounter>> counterListMap = new EnumMap<>(propertyEnum);
            // Start at 1, first counter defines instance filter
            for (int i = 1; i < props.length; i++) {
                T prop = props[i];
                List<PerfDataKit.PerfCounter> counterList = new ArrayList<>(instances.size());
                for (String instance : instances) {
                    PerfDataKit.PerfCounter counter = PerfDataKit
                            .createCounter(perfObject, instance, ((PdhCounterWildcardProperty) prop).getCounter());
                    if (!pdhQueryHandler.addCounterToQuery(counter)) {
                        return Pair.of(Collections.emptyList(), Collections.emptyMap());
                    }
                    counterList.add(counter);
                }
                counterListMap.put(prop, counterList);
            }
            // And then query. Zero timestamp means update failed
            if (0 < pdhQueryHandler.updateQuery()) {
                // Start at 1, first counter defines instance filter
                for (int i = 1; i < props.length; i++) {
                    T prop = props[i];
                    valuesMap.put(
                            prop,
                            counterListMap.getOrDefault(prop, Collections.emptyList()).stream()
                                    .map(pdhQueryHandler::queryCounter).collect(Collectors.toList()));
                }
            } else {
                return Pair.of(Collections.emptyList(), Collections.emptyMap());
            }
        }
        return Pair.of(instances, valuesMap);
    }

    /**
     * Query the a Performance Counter using WMI for values corresponding to the property enum.
     *
     * @param <T>          The enum type of {@code propertyEnum}
     * @param propertyEnum An enum which implements {@link PerfCounterQuery.PdhCounterProperty} and contains the WMI
     *                     field (Enum value) and PDH Counter string (instance and counter)
     * @param wmiClass     The WMI PerfData_RawData_* class corresponding to the PDH object
     * @return An pair containing a list of instances and an {@link EnumMap} of the corresponding values indexed by
     *         {@code propertyEnum} on success, or an empty list and empty map if the WMI query failed.
     */
    public static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryInstancesAndValuesFromWMI(
            Class<T> propertyEnum,
            String wmiClass) {
        List<String> instances = new ArrayList<>();
        EnumMap<T, List<Long>> valuesMap = new EnumMap<>(propertyEnum);
        WmiQuery<T> query = new WmiQuery<>(wmiClass, propertyEnum);
        WmiResult<T> result = Objects.requireNonNull(WmiQueryHandler.createInstance()).queryWMI(query);
        if (result.getResultCount() > 0) {
            for (T prop : propertyEnum.getEnumConstants()) {
                // First element is instance name
                if (prop.ordinal() == 0) {
                    for (int i = 0; i < result.getResultCount(); i++) {
                        instances.add(WmiKit.getString(result, prop, i));
                    }
                } else {
                    List<Long> values = new ArrayList<>();
                    for (int i = 0; i < result.getResultCount(); i++) {
                        switch (result.getCIMType(prop)) {
                            case Wbemcli.CIM_UINT16:
                                values.add((long) WmiKit.getUint16(result, prop, i));
                                break;

                            case Wbemcli.CIM_UINT32:
                                values.add(WmiKit.getUint32asLong(result, prop, i));
                                break;

                            case Wbemcli.CIM_UINT64:
                                values.add(WmiKit.getUint64(result, prop, i));
                                break;

                            case Wbemcli.CIM_DATETIME:
                                values.add(WmiKit.getDateTime(result, prop, i).toInstant().toEpochMilli());
                                break;

                            default:
                                throw new ClassCastException("Unimplemented CIM Type Mapping.");
                        }
                    }
                    valuesMap.put(prop, values);
                }
            }
        }
        return Pair.of(instances, valuesMap);
    }

    /**
     * Contract for Counter Property Enums
     */
    public interface PdhCounterWildcardProperty {

        /**
         * Returns the counter name or instance filter.
         *
         * @return Returns the counter. The first element of the enum will return the instance filter rather than a
         *         counter.
         */
        String getCounter();

    }

    /**
     * Collects all instances per counter and aligns their values by instance name.
     *
     * @param <T>    the counter property type
     * @param type   the property class
     * @param props  the filter and counter properties
     * @param object the performance object
     * @param filter the instance filter
     * @return aligned values, or {@code null} to use the existing query fallback
     */
    private static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> queryCounterArrays(
            Class<T> type,
            T[] props,
            String object,
            String filter) {
        try (PreparedQuery<T> query = prepare(type, props, object, filter)) {
            return query == null ? null : query.read();
        }
    }

    /**
     * Opens a wildcard query that can be collected repeatedly.
     *
     * @param <T>    the counter property type
     * @param type   the counter property enum
     * @param object the performance object
     * @return the prepared query, or {@code null} if a counter could not be added
     */
    public static <T extends Enum<T> & PdhCounterWildcardProperty> PreparedQuery<T> prepare(
            Class<T> type,
            String object) {
        T[] props = type.getEnumConstants();
        if (props.length < Normal._2) {
            throw new IllegalArgumentException(
                    "Enum " + type.getName() + " must have at least two elements, an instance filter and a counter.");
        }
        return prepare(type, props, object, props[Normal._0].getCounter().toLowerCase(Locale.ROOT));
    }

    /**
     * Adds the wildcard counters of one object to a single PDH query.
     *
     * @param <T>    the counter property type
     * @param type   the counter enum class
     * @param props  the filter and counter properties
     * @param object the performance object
     * @param filter the normalized instance filter
     * @return the owned query, or {@code null} if setup fails
     */
    private static <T extends Enum<T>> PreparedQuery<T> prepare(
            Class<T> type,
            T[] props,
            String object,
            String filter) {
        PerfCounterQueryHandler query = new PerfCounterQueryHandler();
        List<PerfDataKit.PerfCounter> counters = new ArrayList<>(props.length - Normal._1);
        for (int i = Normal._1; i < props.length; i++) {
            var counter = PerfDataKit
                    .createCounter(object, Symbol.STAR, ((PdhCounterWildcardProperty) props[i]).getCounter());
            if (!query.addCounterToQuery(counter)) {
                query.close();
                return null;
            }
            counters.add(counter);
        }
        return new PreparedQuery<>(type, props, filter, query, counters);
    }

    /**
     * A wildcard PDH query with counters held open until closed. Calls must be serialized by the owner.
     *
     * @param <T> the counter property type
     */
    public static final class PreparedQuery<T extends Enum<T>> implements AutoCloseable {

        /**
         * The counter property enum class.
         */
        private final Class<T> type;
        /**
         * The instance filter and counter properties.
         */
        private final T[] props;
        /**
         * The normalized instance filter.
         */
        private final String filter;
        /**
         * The native query owner.
         */
        private final PerfCounterQueryHandler query;
        /**
         * The counters in property order, excluding the instance filter.
         */
        private final List<PerfDataKit.PerfCounter> counters;

        /**
         * Retains a query after all its counters have been added.
         *
         * @param type     the counter property enum class
         * @param props    the enum values
         * @param filter   the normalized instance filter
         * @param query    the open PDH query
         * @param counters the counters in property order
         */
        private PreparedQuery(Class<T> type, T[] props, String filter, PerfCounterQueryHandler query,
                List<PerfDataKit.PerfCounter> counters) {
            this.type = type;
            this.props = props;
            this.filter = filter;
            this.query = query;
            this.counters = counters;
        }

        /**
         * Collects and aligns the latest values for each instance.
         *
         * @return the aligned values, or {@code null} if they could not be read
         */
        public Pair<List<String>, Map<T, List<Long>>> read() {
            if (query.updateQuery() <= 0) {
                return null;
            }
            List<List<PerfDataKit.CounterSample>> arrays = new ArrayList<>(counters.size());
            for (PerfDataKit.PerfCounter counter : counters) {
                List<PerfDataKit.CounterSample> samples = query.queryCounterArray(counter);
                if (samples == null) {
                    return null;
                }
                arrays.add(samples);
            }
            return alignSamples(type, props, filter, arrays);
        }

        /**
         * Releases the query and its counters.
         */
        @Override
        public void close() {
            query.close();
        }

    }

    /**
     * Aligns arrays from the same PDH collection by position. Names are not unique: several processes may have the same
     * executable name.
     *
     * @param <T>    the counter property type
     * @param type   the enum of counter properties
     * @param props  the enum values, with the filter first
     * @param filter the normalized instance filter
     * @param arrays the counter arrays in property order
     * @return the matching samples, or {@code null} if the arrays describe different instances
     */
    static <T extends Enum<T>> Pair<List<String>, Map<T, List<Long>>> alignSamples(
            Class<T> type,
            T[] props,
            String filter,
            List<List<PerfDataKit.CounterSample>> arrays) {
        if (arrays.isEmpty() || arrays.size() != props.length - Normal._1) {
            return null;
        }
        List<PerfDataKit.CounterSample> first = arrays.getFirst();
        List<String> names = new ArrayList<>();
        List<Integer> matching = new ArrayList<>();
        for (int i = Normal._0; i < first.size(); i++) {
            String name = first.get(i).name();
            if (Parsing.wildcardMatch(name.toLowerCase(Locale.ROOT), filter)) {
                names.add(name);
                matching.add(i);
            }
        }
        EnumMap<T, List<Long>> values = new EnumMap<>(type);
        for (int i = Normal._0; i < arrays.size(); i++) {
            List<PerfDataKit.CounterSample> samples = arrays.get(i);
            if (samples.size() != first.size()) {
                return null;
            }
            for (int j = Normal._0; j < samples.size(); j++) {
                if (!samples.get(j).name().equals(first.get(j).name())) {
                    return null;
                }
            }
            values.put(props[i + Normal._1], matching.stream().map(j -> samples.get(j).value()).toList());
        }
        return Pair.of(names, values);
    }

}
