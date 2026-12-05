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
package org.miaixz.bus.health;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;

/**
 * Caches user ID and group mappings temporarily on Unix systems to resolve process ownership. The cache expires after
 * one minute.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class IdGroup {

    /**
     * SupplierX for a map of user IDs to usernames, with the cache fully refreshed after 5 minutes.
     */
    private static final SupplierX<Map<String, String>> USERS_ID_MAP = Memoizer
            .memoize(IdGroup::getUserMap, TimeUnit.MINUTES.toNanos(5));

    /**
     * SupplierX for a map of group IDs to group names, with the cache fully refreshed after 5 minutes.
     */
    private static final SupplierX<Map<String, String>> GROUPS_ID_MAP = Memoizer
            .memoize(IdGroup::getGroupMap, TimeUnit.MINUTES.toNanos(5));

    /**
     * Flag indicating whether the current process has elevated privileges (e.g., sudo / Administrator), determined by
     * checking if the output of "id -u" is 0.
     */
    private static final boolean ELEVATED = 0 == Parsing.parseIntOrDefault(Executor.getFirstAnswer("id -u"), -1);

    /**
     * Constructs a new IdGroup instance.
     */
    public IdGroup() {
        // No initialization required.
    }

    /**
     * Checks if the current process has elevated privileges, such as sudo or Administrator.
     *
     * @return {@code true} if the current process has elevated privileges, {@code false} otherwise.
     */
    public static boolean isElevated() {
        return ELEVATED;
    }

    /**
     * Retrieves the username associated with the given user ID.
     *
     * @param userId The user ID.
     * @return The username corresponding to the user ID, or {@link Normal#UNKNOWN} if not found.
     */
    public static String getUser(String userId) {
        // If the value is in the cached /etc/passwd, return it; otherwise, execute getent passwd uid.
        String name = USERS_ID_MAP.get().get(userId);
        return name == null ? getentPasswd(userId) : name;
    }

    /**
     * Retrieves the group name associated with the given group ID.
     *
     * @param groupId The group ID.
     * @return The group name corresponding to the group ID, or {@link Normal#UNKNOWN} if not found.
     */
    public static String getGroupName(String groupId) {
        // If the value is in the cached /etc/group, return it; otherwise, execute getent group gid.
        String name = GROUPS_ID_MAP.get().get(groupId);
        return name == null ? getentGroup(groupId) : name;
    }

    /**
     * Retrieves a map of user IDs to usernames.
     *
     * @return A map of user IDs to usernames parsed from the {@code /etc/passwd} file.
     */
    private static Map<String, String> getUserMap() {
        return parsePasswd(Builder.readFile("/etc/passwd"));
    }

    /**
     * Retrieves the username for a given user ID using the {@code getent passwd} command.
     *
     * @param userId The user ID.
     * @return The username, or {@link Normal#UNKNOWN} if it cannot be retrieved.
     */
    private static String getentPasswd(String userId) {
        if (Platform.isAIX()) {
            return Normal.UNKNOWN;
        }
        Map<String, String> newUsers = parsePasswd(Executor.runNative("getent passwd " + userId));
        // Add new users to the user map for subsequent queries
        Map<String, String> users = USERS_ID_MAP.get();
        users.putAll(newUsers);
        String name = newUsers.getOrDefault(userId, Normal.UNKNOWN);
        String cached = users.putIfAbsent(userId, name);
        return cached == null ? name : cached;
    }

    /**
     * Parses the content of a passwd file to generate a map of user IDs to usernames.
     *
     * @param passwd A list of lines from the passwd file content.
     * @return A map of user IDs to usernames.
     */
    private static Map<String, String> parsePasswd(List<String> passwd) {
        Map<String, String> userMap = new ConcurrentHashMap<>();
        // See man 5 passwd for field information
        for (String entry : passwd) {
            String[] split = entry.split(Symbol.COLON);
            if (split.length > 2) {
                String userName = split[0];
                String uid = split[2];
                // Allow multiple entries for the same user ID, use the first one
                userMap.putIfAbsent(uid, userName);
            }
        }
        return userMap;
    }

    /**
     * Retrieves a map of group IDs to group names.
     *
     * @return A map of group IDs to group names parsed from the {@code /etc/group} file.
     */
    private static Map<String, String> getGroupMap() {
        return parseGroup(Builder.readFile("/etc/group"));
    }

    /**
     * Retrieves the group name for a given group ID using the {@code getent group} command.
     *
     * @param groupId The group ID.
     * @return The group name, or {@link Normal#UNKNOWN} if it cannot be retrieved.
     */
    private static String getentGroup(String groupId) {
        if (Platform.isAIX()) {
            return Normal.UNKNOWN;
        }
        Map<String, String> newGroups = parseGroup(Executor.runNative("getent group " + groupId));
        // Add new groups to the group map for subsequent queries
        Map<String, String> groups = GROUPS_ID_MAP.get();
        groups.putAll(newGroups);
        String name = newGroups.getOrDefault(groupId, Normal.UNKNOWN);
        String cached = groups.putIfAbsent(groupId, name);
        return cached == null ? name : cached;
    }

    /**
     * Parses the content of a group file to generate a map of group IDs to group names.
     *
     * @param group A list of lines from the group file content.
     * @return A map of group IDs to group names.
     */
    private static Map<String, String> parseGroup(List<String> group) {
        Map<String, String> groupMap = new ConcurrentHashMap<>();
        // See man 5 group for field information
        for (String entry : group) {
            String[] split = entry.split(Symbol.COLON);
            if (split.length > 2) {
                String groupName = split[0];
                String gid = split[2];
                groupMap.putIfAbsent(gid, groupName);
            }
        }
        return groupMap;
    }

}
