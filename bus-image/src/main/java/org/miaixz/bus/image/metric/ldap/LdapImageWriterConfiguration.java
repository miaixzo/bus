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
package org.miaixz.bus.image.metric.ldap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;

import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attributes;
import javax.naming.directory.BasicAttributes;
import javax.naming.directory.ModificationItem;
import javax.naming.directory.SearchResult;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.image.Device;
import org.miaixz.bus.image.builtin.ldap.LdapBuilder;
import org.miaixz.bus.image.builtin.ldap.LdapDicomConfigurationExtension;
import org.miaixz.bus.image.metric.api.ConfigurationChanges;
import org.miaixz.bus.image.nimble.codec.ImageWriterFactory;
import org.miaixz.bus.image.nimble.codec.ImageWriterFactory.ImageWriterParam;
import org.miaixz.bus.image.nimble.extend.ImageWriterExtension;

/**
 * LDAP configuration extension for device-specific image-writer factories and their parameters.
 *
 * @author Kimi Liu
 */
public class LdapImageWriterConfiguration extends LdapDicomConfigurationExtension {

    /**
     * The cn image writer factory value.
     */
    private static final String CN_IMAGE_WRITER_FACTORY = "cn=Image Writer Factory,";

    /**
     * Constructs a new LdapImageWriterConfiguration instance.
     */
    public LdapImageWriterConfiguration() {
        // No initialization required.
    }

    /**
     * Stores the childs.
     *
     * @param diffs    the diffs.
     * @param deviceDN the device dn.
     * @param device   the device.
     * @throws NamingException if the operation cannot be completed.
     */
    @Override
    protected void storeChilds(ConfigurationChanges diffs, String deviceDN, Device device) throws NamingException {
        ImageWriterExtension ext = device.getDeviceExtension(ImageWriterExtension.class);
        if (ext != null)
            store(diffs, deviceDN, ext.getImageWriterFactory());
    }

    /**
     * Executes the dn of operation.
     *
     * @param tsuid          the tsuid.
     * @param imageWritersDN the image writers dn.
     * @return the operation result.
     */
    private String dnOf(String tsuid, String imageWritersDN) {
        return LdapBuilder.dnOf("dicomTransferSyntax", tsuid, imageWritersDN);
    }

    /**
     * Executes the store operation.
     *
     * @param diffs    the diffs.
     * @param deviceDN the device dn.
     * @param factory  the factory.
     * @throws NamingException if the operation cannot be completed.
     */
    private void store(ConfigurationChanges diffs, String deviceDN, ImageWriterFactory factory) throws NamingException {
        String imageWritersDN = CN_IMAGE_WRITER_FACTORY + deviceDN;
        config.createSubcontext(
                imageWritersDN,
                LdapBuilder.attrs("dcmImageWriterFactory", "cn", "Image Writer Factory"));
        for (Entry<String, ImageWriterParam> entry : factory.getEntries()) {
            String tsuid = entry.getKey();
            ConfigurationChanges.ModifiedObject ldapObj1 = ConfigurationChanges
                    .addModifiedObjectIfVerbose(diffs, imageWritersDN, ConfigurationChanges.ChangeType.C);
            config.createSubcontext(
                    dnOf(tsuid, imageWritersDN),
                    storeTo(ldapObj1, tsuid, entry.getValue(), new BasicAttributes(true)));
        }
    }

    /**
     * Stores the to.
     *
     * @param ldapObj the ldap obj.
     * @param tsuid   the tsuid.
     * @param param   the param.
     * @param attrs   the attrs.
     * @return the operation result.
     */
    private Attributes storeTo(
            ConfigurationChanges.ModifiedObject ldapObj,
            String tsuid,
            ImageWriterParam param,
            Attributes attrs) {
        attrs.put("objectclass", "dcmImageWriter");
        attrs.put("dicomTransferSyntax", tsuid);
        attrs.put("dcmIIOFormatName", param.formatName);
        LdapBuilder.storeNotNullOrDef(ldapObj, attrs, "dcmJavaClassName", param.className, null);
        LdapBuilder.storeNotNullOrDef(ldapObj, attrs, "dcmPatchJPEGLS", param.patchJPEGLS, null);
        LdapBuilder.storeNotEmpty(ldapObj, attrs, "dcmImageWriteParam", param.getImageWriteParams());
        return attrs;
    }

    /**
     * Loads the childs.
     *
     * @param device   the device.
     * @param deviceDN the device dn.
     * @throws NamingException   if the operation cannot be completed.
     * @throws InternalException if the operation cannot be completed.
     */
    @Override
    protected void loadChilds(Device device, String deviceDN) throws NamingException, InternalException {
        String imageWritersDN = CN_IMAGE_WRITER_FACTORY + deviceDN;
        try {
            config.getAttributes(imageWritersDN);
        } catch (NameNotFoundException e) {
            return;
        }

        ImageWriterFactory factory = new ImageWriterFactory();
        NamingEnumeration<SearchResult> ne = config.search(imageWritersDN, "(objectclass=dcmImageWriter)");
        try {
            while (ne.hasMore()) {
                SearchResult sr = ne.next();
                Attributes attrs = sr.getAttributes();
                factory.put(
                        LdapBuilder.stringValue(attrs.get("dicomTransferSyntax"), null),
                        new ImageWriterParam(LdapBuilder.stringValue(attrs.get("dcmIIOFormatName"), null),
                                LdapBuilder.stringValue(attrs.get("dcmJavaClassName"), null),
                                LdapBuilder.stringValue(attrs.get("dcmPatchJPEGLS"), null),
                                LdapBuilder.stringArray(attrs.get("dcmImageWriteParam"))));
            }
        } finally {
            LdapBuilder.safeClose(ne);
        }
        device.addDeviceExtension(new ImageWriterExtension(factory));
    }

    /**
     * Executes the merge childs operation.
     *
     * @param diffs    the diffs.
     * @param prev     the prev.
     * @param device   the device.
     * @param deviceDN the device dn.
     * @throws NamingException if the operation cannot be completed.
     */
    @Override
    protected void mergeChilds(ConfigurationChanges diffs, Device prev, Device device, String deviceDN)
            throws NamingException {
        ImageWriterExtension prevExt = prev.getDeviceExtension(ImageWriterExtension.class);
        ImageWriterExtension ext = device.getDeviceExtension(ImageWriterExtension.class);
        if (ext == null && prevExt == null)
            return;

        String dn = CN_IMAGE_WRITER_FACTORY + deviceDN;
        if (ext == null) {
            config.destroySubcontextWithChilds(dn);
            ConfigurationChanges.addModifiedObject(diffs, dn, ConfigurationChanges.ChangeType.D);
        } else if (prevExt == null) {
            store(diffs, deviceDN, ext.getImageWriterFactory());
        } else {
            merge(diffs, prevExt.getImageWriterFactory(), ext.getImageWriterFactory(), dn);
        }
    }

    /**
     * Executes the merge operation.
     *
     * @param diffs          the diffs.
     * @param prev           the prev.
     * @param factory        the factory.
     * @param imageWritersDN the image writers dn.
     * @throws NamingException if the operation cannot be completed.
     */
    private void merge(
            ConfigurationChanges diffs,
            ImageWriterFactory prev,
            ImageWriterFactory factory,
            String imageWritersDN) throws NamingException {
        for (Entry<String, ImageWriterParam> entry : prev.getEntries()) {
            String tsuid = entry.getKey();
            if (factory.get(tsuid) == null) {
                String dn = dnOf(tsuid, imageWritersDN);
                config.destroySubcontext(dn);
                ConfigurationChanges.addModifiedObject(diffs, dn, ConfigurationChanges.ChangeType.D);
            }
        }
        for (Entry<String, ImageWriterParam> entry : factory.getEntries()) {
            String tsuid = entry.getKey();
            String dn = dnOf(tsuid, imageWritersDN);
            ImageWriterParam prevParam = prev.get(tsuid);
            if (prevParam == null) {
                ConfigurationChanges.ModifiedObject ldapObj = ConfigurationChanges
                        .addModifiedObject(diffs, dn, ConfigurationChanges.ChangeType.C);
                config.createSubcontext(
                        dn,
                        storeTo(
                                ConfigurationChanges.nullifyIfNotVerbose(diffs, ldapObj),
                                tsuid,
                                entry.getValue(),
                                new BasicAttributes(true)));
            } else {
                ConfigurationChanges.ModifiedObject ldapObj = ConfigurationChanges
                        .addModifiedObject(diffs, dn, ConfigurationChanges.ChangeType.U);
                config.modifyAttributes(dn, storeDiffs(ldapObj, prevParam, entry.getValue(), new ArrayList<>()));
                ConfigurationChanges.removeLastIfEmpty(diffs, ldapObj);
            }
        }
    }

    /**
     * Stores the diffs.
     *
     * @param ldapObj   the ldap obj.
     * @param prevParam the prev param.
     * @param param     the param.
     * @param mods      the mods.
     * @return the operation result.
     */
    private List<ModificationItem> storeDiffs(
            ConfigurationChanges.ModifiedObject ldapObj,
            ImageWriterParam prevParam,
            ImageWriterParam param,
            List<ModificationItem> mods) {
        LdapBuilder.storeDiffObject(ldapObj, mods, "dcmIIOFormatName", prevParam.formatName, param.formatName, null);
        LdapBuilder.storeDiffObject(ldapObj, mods, "dcmJavaClassName", prevParam.className, param.className, null);
        LdapBuilder.storeDiffObject(ldapObj, mods, "dcmPatchJPEGLS", prevParam.patchJPEGLS, param.patchJPEGLS, null);
        LdapBuilder.storeDiff(
                ldapObj,
                mods,
                "dcmImageWriteParam",
                prevParam.getImageWriteParams(),
                param.getImageWriteParams());
        return mods;
    }

}
