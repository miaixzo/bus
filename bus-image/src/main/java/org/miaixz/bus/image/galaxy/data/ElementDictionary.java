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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import org.miaixz.bus.image.galaxy.dict.PrivateDictionaryLoader;

/**
 * Abstract base class for DICOM Element Dictionaries. Implementations provide mappings between DICOM tags, their Value
 * Representations (VRs), and keywords. This class supports both standard and private DICOM elements.
 * <p>
 * Exact creator lookup first consults a lazily discovered external SPI snapshot, then the built-in resource index.
 * Null, empty and unknown creators select the standard dictionary. Refresh replaces only the external provider
 * snapshot; immutable built-in dictionaries remain cached. Native Image can rediscover only providers included at image
 * build time.
 *
 * @author Kimi Liu
 */
public abstract class ElementDictionary {

    /**
     * Lock protecting external provider discovery and atomic snapshot replacement.
     */
    private static final Object lock = new Object();

    /**
     * Immutable external provider snapshot, created lazily using the discovering thread's context class loader.
     */
    private static volatile Map<String, ElementDictionary> map;

    /**
     * Whether provider constructors are being invoked under the discovery lock.
     */
    private static boolean loadingProviders;

    /**
     * The private creator ID associated with this dictionary, or {@code null} for the standard dictionary.
     */
    private final String privateCreator;

    /**
     * Class exposing public static tag fields for reflective keyword lookup, or null for dictionaries with custom
     * lookup.
     */
    private final Class<?> tagClass;

    /**
     * Constructs an {@code ElementDictionary} with the specified private creator and tag class.
     *
     * @param privateCreator The private creator ID, or {@code null} for the standard dictionary.
     * @param tagClass       Class exposing public static tag fields, or null when keyword lookup is overridden.
     */
    public ElementDictionary(String privateCreator, Class<?> tagClass) {
        this.privateCreator = privateCreator;
        this.tagClass = tagClass;
    }

    /**
     * Returns the standard DICOM Element Dictionary.
     *
     * @return The standard {@code ElementDictionary} instance.
     */
    public static ElementDictionary getStandardElementDictionary() {
        return StandardElementDictionary.INSTANCE;
    }

    /**
     * Returns the dictionary for an exact private creator ID. External SPI providers override built-in resource
     * dictionaries; unknown, null and empty creators fall back to the standard dictionary. Built-in lookups do not load
     * generated vendor classes, and unknown creators are not retained in an unbounded negative cache.
     *
     * @param privateCreator The private creator ID, or {@code null} for the standard dictionary.
     * @return The appropriate {@code ElementDictionary} instance.
     * @throws ServiceConfigurationError if an external provider is invalid or multiple providers claim one creator
     * @throws IllegalStateException     if provider discovery is recursive or the built-in resource is invalid
     */
    public static ElementDictionary getElementDictionary(String privateCreator) {
        if (privateCreator == null || privateCreator.isEmpty())
            return getStandardElementDictionary();
        Map<String, ElementDictionary> providers = map;
        if (providers == null) {
            synchronized (lock) {
                providers = map;
                if (providers == null)
                    map = providers = discoverProviders();
            }
        }
        ElementDictionary dictionary = providers.get(privateCreator);
        if (dictionary != null)
            return dictionary;
        dictionary = PrivateDictionaryLoader.getElementDictionary(privateCreator);
        return dictionary != null ? dictionary : getStandardElementDictionary();
    }

    /**
     * Re-discovers external providers using the calling thread's context class loader, then atomically publishes a new
     * snapshot. A failed refresh preserves the old snapshot. Immutable built-in dictionaries remain valid. Native Image
     * can only rediscover providers already included when its executable was built.
     *
     * @throws ServiceConfigurationError if a provider is invalid or its creator conflicts with another provider
     * @throws IllegalStateException     if provider discovery is recursive
     */
    public static void reload() {
        synchronized (lock) {
            map = discoverProviders();
        }
    }

    /**
     * Builds an external provider snapshot while holding the discovery lock, without publishing partial state.
     *
     * @return an immutable, unambiguous map of external creators
     * @throws ServiceConfigurationError if providers are malformed or ambiguous
     * @throws IllegalStateException     if a provider recursively requests discovery
     */
    private static Map<String, ElementDictionary> discoverProviders() {
        if (loadingProviders)
            throw new IllegalStateException("Recursive DICOM dictionary provider discovery");
        loadingProviders = true;
        try {
            Map<String, ElementDictionary> discovered = new LinkedHashMap<>();
            for (ElementDictionary dictionary : ServiceLoader.load(ElementDictionary.class)) {
                String creator = dictionary.getPrivateCreator();
                if (creator == null || creator.isEmpty())
                    throw new ServiceConfigurationError("Empty private creator: " + dictionary.getClass().getName());
                if (discovered.putIfAbsent(creator, dictionary) != null)
                    throw new ServiceConfigurationError("Duplicate private creator: " + creator);
            }
            return Map.copyOf(discovered);
        } finally {
            loadingProviders = false;
        }
    }

    /**
     * Returns the Value Representation (VR) for the given DICOM tag and private creator.
     *
     * @param tag            The DICOM tag.
     * @param privateCreator The private creator ID, or {@code null} for standard elements.
     * @return The {@link VR} for the specified tag.
     */
    public static VR vrOf(int tag, String privateCreator) {
        return getElementDictionary(privateCreator).vrOf(tag);
    }

    /**
     * Returns the keyword for the given DICOM tag and private creator.
     *
     * @param tag            The DICOM tag.
     * @param privateCreator The private creator ID, or {@code null} for standard elements.
     * @return The keyword for the specified tag.
     */
    public static String keywordOf(int tag, String privateCreator) {
        return getElementDictionary(privateCreator).keywordOf(tag);
    }

    /**
     * Returns the DICOM tag for the given keyword and private creator ID.
     *
     * @param keyword          The keyword to look up.
     * @param privateCreatorID The private creator ID, or {@code null} for standard elements.
     * @return The DICOM tag, or -1 if not found.
     */
    public static int tagForKeyword(String keyword, String privateCreatorID) {
        return getElementDictionary(privateCreatorID).tagForKeyword(keyword);
    }

    /**
     * Returns the private creator ID associated with this dictionary.
     *
     * @return The private creator ID, or {@code null} if this is the standard dictionary.
     */
    public String getPrivateCreator() {
        return privateCreator;
    }

    /**
     * Abstract method to be implemented by concrete dictionary classes to return the Value Representation (VR) for a
     * given DICOM tag.
     *
     * @param tag The DICOM tag.
     * @return The {@link VR} for the specified tag.
     */
    public abstract VR vrOf(int tag);

    /**
     * Abstract method to be implemented by concrete dictionary classes to return the keyword for a given DICOM tag.
     *
     * @param tag The DICOM tag.
     * @return The keyword for the specified tag.
     */
    public abstract String keywordOf(int tag);

    /**
     * Returns the tag of the corresponding Time (TM) attribute for a given Date (DA) attribute tag. This is typically
     * used for combined Date-Time attributes.
     *
     * @param daTag The tag of the Date (DA) attribute.
     * @return The tag of the corresponding Time (TM) attribute, or 0 if not applicable.
     */
    public int tmTagOf(int daTag) {
        return 0;
    }

    /**
     * Returns the tag of the corresponding Date (DA) attribute for a given Time (TM) attribute tag. This is typically
     * used for combined Date-Time attributes.
     *
     * @param tmTag The tag of the Time (TM) attribute.
     * @return The tag of the corresponding Date (DA) attribute, or 0 if not applicable.
     */
    public int daTagOf(int tmTag) {
        return 0;
    }

    /**
     * Returns the DICOM tag for a given keyword by reading the matching public static tag field from {@code tagClass}.
     * Returns -1 when no tag class is configured or the field cannot be resolved as an integer value. Resource-backed
     * dictionaries override this method with their non-reflective alias lookup.
     *
     * @param keyword The keyword to look up.
     * @return The DICOM tag, or -1 if not found.
     */
    public int tagForKeyword(String keyword) {
        if (tagClass != null)
            try {
                return tagClass.getField(keyword).getInt(null);
            } catch (Exception ignore) {
            }
        return -1;
    }

}
