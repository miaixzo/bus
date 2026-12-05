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
package org.miaixz.bus.image.galaxy.io;

import javax.xml.transform.*;
import javax.xml.transform.sax.SAXResult;
import javax.xml.transform.sax.TransformerHandler;

import org.xml.sax.SAXException;

import org.miaixz.bus.image.galaxy.data.Attributes;

/**
 * Connects DICOM attribute readers and SAX writers to XSLT transformation handlers.
 *
 * @author Kimi Liu
 */
public abstract class SAXTransformer {

    /**
     * Constructs a new {@code SAXTransformer} instance.
     */
    public SAXTransformer() {
        // No initialization required.
    }

    /**
     * Gets the sax writer.
     *
     * @param templates the templates.
     * @param result    the result.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Templates templates, Attributes result)
            throws TransformerConfigurationException {
        return getSAXWriter(templates, result, null);
    }

    /**
     * Gets the sax writer.
     *
     * @param templates the templates.
     * @param result    the result.
     * @param setup     the setup.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Templates templates, Attributes result, SetupTransformer setup)
            throws TransformerConfigurationException {
        return getSAXWriter(templates, new SAXResult(new ContentHandlerAdapter(result)), setup);
    }

    /**
     * Gets the sax writer.
     *
     * @param templates the templates.
     * @param result    the result.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Templates templates, Result result) throws TransformerConfigurationException {
        return getSAXWriter(templates, result, null);
    }

    /**
     * Gets the sax writer.
     *
     * @param templates the templates.
     * @param result    the result.
     * @param setup     the setup.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Templates templates, Result result, SetupTransformer setup)
            throws TransformerConfigurationException {
        return getSAXWriter(SAXTransformerFactoryHolder.factory.newTransformerHandler(templates), result, setup);
    }

    /**
     * Gets the sax writer.
     *
     * @param result the result.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Result result) throws TransformerConfigurationException {
        return getSAXWriter(result, null);
    }

    /**
     * Gets the sax writer.
     *
     * @param result the result.
     * @param setup  the setup.
     * @return the sax writer.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static SAXWriter getSAXWriter(Result result, SetupTransformer setup)
            throws TransformerConfigurationException {
        return getSAXWriter(SAXTransformerFactoryHolder.factory.newTransformerHandler(), result, setup);
    }

    /**
     * Gets the sax writer.
     *
     * @param th     the th.
     * @param result the result.
     * @param setup  the setup.
     * @return the sax writer.
     */
    private static SAXWriter getSAXWriter(TransformerHandler th, Result result, SetupTransformer setup) {
        th.setResult(result);
        if (setup != null)
            setup.setup(th.getTransformer());
        return new SAXWriter(th);
    }

    /**
     * Executes the transform operation.
     *
     * @param ds                          the ds.
     * @param templates                   the templates.
     * @param includeNameSpaceDeclaration the include name space declaration.
     * @param includeKeword               the include keword.
     * @return the operation result.
     * @throws SAXException                      if the operation cannot be completed.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static Attributes transform(
            Attributes ds,
            Templates templates,
            boolean includeNameSpaceDeclaration,
            boolean includeKeword) throws SAXException, TransformerConfigurationException {
        return transform(ds, templates, includeNameSpaceDeclaration, includeKeword, null);
    }

    /**
     * Executes the transform operation.
     *
     * @param ds                          the ds.
     * @param templates                   the templates.
     * @param includeNameSpaceDeclaration the include name space declaration.
     * @param includeKeword               the include keword.
     * @param setup                       the setup.
     * @return the operation result.
     * @throws SAXException                      if the operation cannot be completed.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static Attributes transform(
            Attributes ds,
            Templates templates,
            boolean includeNameSpaceDeclaration,
            boolean includeKeword,
            SetupTransformer setup) throws SAXException, TransformerConfigurationException {
        Attributes modify = new Attributes();
        SAXWriter w = SAXTransformer.getSAXWriter(templates, modify, setup);
        w.setIncludeNamespaceDeclaration(includeNameSpaceDeclaration);
        w.setIncludeKeyword(includeKeword);
        w.write(ds);
        return modify;
    }

    /**
     * Executes the new templates operation.
     *
     * @param source the source.
     * @return the operation result.
     * @throws TransformerConfigurationException if the operation cannot be completed.
     */
    public static Templates newTemplates(Source source) throws TransformerConfigurationException {
        return SAXTransformerFactoryHolder.factory.newTemplates(source);
    }

    /**
     * Configures a transformer before processing a dataset, for example by supplying stylesheet parameters.
     *
     * @author Kimi Liu
     */
    public interface SetupTransformer {

        /**
         * Sets the up.
         *
         * @param transformer the transformer.
         */
        void setup(Transformer transformer);

    }

}
