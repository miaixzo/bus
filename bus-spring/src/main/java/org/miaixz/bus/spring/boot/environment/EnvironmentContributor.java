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
package org.miaixz.bus.spring.boot.environment;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Contributes configuration after Spring Boot loads Config Data and before it initializes logging and the application
 * context. Bus executes contributors in ascending order, using the class name to break ties. Contributors with an
 * execution dependency must declare distinct orders.
 * <p>
 * Contributors before configuration selection may prepare bootstrap inputs. Later contributors derive their values from
 * the selected environment. In remote mode they must preserve the remote snapshot as the application configuration
 * source.
 *
 * @author Kimi Liu
 */
public interface EnvironmentContributor extends EnvironmentPostProcessor, Ordered {

    /**
     * Order of the contributor that selects the application configuration source.
     */
    int CONFIGURATION_SOURCE_ORDER = 0;

    /**
     * Order of the contributor that derives logging properties from the selected environment.
     */
    int LOGGING_ORDER = 1000;

    /**
     * Order of the contributor that supplies framework defaults.
     */
    int DEFAULTS_ORDER = 2000;

    /**
     * Completes contribution after all processors have run and Bus has installed its version properties.
     * Implementations may register further validation and must leave the property sources unchanged.
     *
     * @param application the Spring Boot application being prepared
     * @param environment the prepared environment for this startup
     */
    default void afterContributions(SpringApplication application, ConfigurableEnvironment environment) {
        // No initialization required.
    }

}
