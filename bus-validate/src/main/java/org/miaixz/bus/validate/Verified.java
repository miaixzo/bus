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
package org.miaixz.bus.validate;

import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.ObjectKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.validate.magic.Checker;
import org.miaixz.bus.validate.magic.Criterion;
import org.miaixz.bus.validate.magic.annotation.*;

/**
 * Represents an object to be validated. Note: When the object to be validated is null, its Class cannot be obtained, so
 * any validation annotations marked on the class will not be executed.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@EqualsAndHashCode(callSuper = false)
public class Verified extends Provider {

    /**
     * Reports invalid validation metadata independently of ordinary field rejections.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-validate", "constraint-metadata");

    /**
     * List of validation criterions.
     */
    private List<Criterion> list;

    /**
     * The value of the property being validated.
     */
    private Object object;

    /**
     * The name of the property being validated.
     */
    private String field;

    /**
     * The validation context.
     */
    private Context context;

    /**
     * Constructs a Verified object with a default validator context.
     *
     * @param object The original object to be validated.
     */
    public Verified(Object object) {
        this.object = object;
        this.context = resolve(Context.newInstance(), new Annotation[0]);
        this.list = new ArrayList<>();
    }

    /**
     * Constructs a Verified object with a parent context.
     *
     * @param object        The original object to be validated.
     * @param parentContext The parent validation context. The current validation environment will inherit all parent
     *                      context information except for the property indicating whether to validate the object's
     *                      internals.
     */
    public Verified(Object object, Context parentContext) {
        this.object = object;
        this.context = resolve(parentContext, new Annotation[0]);
        this.list = new ArrayList<>();
    }

    /**
     * Constructs a Verified object with a default validator context.
     *
     * @param object      The original object to be validated.
     * @param annotations All annotations on the object to be validated.
     */
    public Verified(Object object, Annotation[] annotations) {
        this.object = object;
        this.context = resolve(Context.newInstance(), annotations);
        this.list = resolve(annotations);
    }

    /**
     * Constructs a Verified object.
     *
     * @param object      The original object to be validated.
     * @param annotations All annotations on the object to be validated.
     * @param context     The parent validation context. The current validation environment will inherit all parent
     *                    context information except for the property indicating whether to validate the object's
     *                    internals.
     */
    public Verified(Object object, Annotation[] annotations, Context context) {
        this.object = object;
        this.context = resolve(context, annotations);
        this.list = resolve(annotations);
    }

    /**
     * Constructs a Verified object.
     *
     * @param object      The original object to be validated.
     * @param annotations All annotations on the object to be validated.
     * @param context     The parent validation context. The current validation environment will inherit all parent
     *                    context information except for the property indicating whether to validate the object's
     *                    internals.
     * @param field       The property information.
     */
    public Verified(Object object, Annotation[] annotations, Context context, String field) {
        this.field = field;
        this.object = object;
        this.context = resolve(context, annotations);
        this.list = resolve(annotations);
    }

    /**
     * Resolves validators based on object annotations.
     *
     * @param annotations The annotation information.
     * @return A list of resolved validation criterions.
     */
    private List<Criterion> resolve(Annotation[] annotations) {
        List<Criterion> list = new ArrayList<>();
        for (Annotation annotation : annotations) {
            if (isAnnotation(annotation)) {
                Criterion criterion = build(annotation, this.object);
                list.add(criterion);
            }
        }
        if (ObjectKit.isNotEmpty(this.object)) {
            Class<?> clazz = this.object.getClass();
            List<Annotation> clazzAnnotations = getAnnotation(clazz);
            for (Annotation annotation : clazzAnnotations) {
                Criterion criterion = build(annotation, this.object);
                list.add(criterion);
            }
        }
        return list;
    }

    /**
     * Configures the validation context based on object annotations.
     *
     * @param context     Validation context associated with the current value.
     * @param annotations The annotation information.
     * @return The configured context.
     */
    private Context resolve(Context context, Annotation[] annotations) {
        Logger.debug(
                true,
                "Validate",
                "Validation context resolution started: objectClass={}, annotationCount={}",
                this.object == null ? null : this.object.getClass().getName(),
                annotations == null ? 0 : annotations.length);
        if (ObjectKit.isNotEmpty(this.object)) {
            Class<?> clazz = this.object.getClass();
            Inside inside = clazz.getAnnotation(Inside.class);
            if (ObjectKit.isNotEmpty(inside)) {
                context.setInside(true);
            }
        }
        for (Annotation annotation : annotations) {
            if (annotation instanceof Valid) {
                context.setInside(((Valid) annotation).inside());
                context.setField(((Valid) annotation).value());
                context.setSkip(((Valid) annotation).skip());
            } else if (annotation instanceof Group) {
                context.addGroups(((Group) annotation).value());
            } else if (annotation instanceof ValidEx) {
                context.setException(((ValidEx) annotation).value());
            } else if (annotation instanceof Inside) {
                context.setInside(true);
            }
        }
        Logger.debug(
                false,
                "Validate",
                "Validation context resolved: inside={}, groupCount={}, selectedFieldCount={}, skippedFieldCount={}",
                context.isInside(),
                context.getGroup() == null ? 0 : context.getGroup().size(),
                context.getField() == null ? 0 : context.getField().length,
                context.getSkip() == null ? 0 : context.getSkip().length);
        return context;
    }

    /**
     * Executes the validation. If the fast-fail property is set to true in the validation context, an exception will be
     * thrown immediately upon the first validation failure.
     *
     * @return The validation result collector.
     */
    public Collector access() {
        Logger.debug(
                true,
                "Validate",
                "Validation execution started: objectClass={}, criterionCount={}, inside={}",
                this.object == null ? null : this.object.getClass().getName(),
                this.list.size(),
                context.isInside());
        Collector collector = new Collector(this);
        Checker checker = context.getChecker();
        for (Criterion p : this.list) {
            Collector result = checker.object(this, p);
            collector.collect(result);
        }
        if (context.isInside()) {
            Collector result = checker.inside(this);
            collector.collect(result);
        }
        Logger.debug(
                false,
                "Validate",
                "Validation execution completed: objectClass={}, resultCount={}, passed={}",
                this.object == null ? null : this.object.getClass().getName(),
                collector.getResult().size(),
                collector.isPass());
        return collector;
    }

    /**
     * Creates a validation criterion object.
     *
     * @param annotation Validation annotation whose metadata defines the criterion.
     * @param object     Value being validated against the annotation.
     * @return The validation criterion object.
     */
    public Criterion build(Annotation annotation, Object object) {
        Assert.isTrue(
                isAnnotation(annotation),
                "Attempt to get information from a non-validation annotation:" + annotation);
        Class<? extends Annotation> annotationType = annotation.annotationType();
        try {
            String[] groups = (String[]) annotationType.getMethod(Builder.GROUP).invoke(annotation);
            String desc = (String) annotationType.getMethod(Consts.DESC).invoke(annotation);
            String code = (String) annotationType.getMethod(Consts.CODE).invoke(annotation);
            String name = (String) annotationType.getMethod(Builder.FIELD).invoke(annotation);
            this.field = Builder.DEFAULT_FIELD.equals(name) ? this.field : name;
            Criterion criterion = new Criterion();
            criterion.setAnnotation(annotation);
            criterion.setCode(code);
            criterion.setDesc(desc);
            criterion.setField(this.field);
            criterion.setGroup(groups);
            criterion.addParam(Builder.FIELD, this.field);
            if (ObjectKit.isNotEmpty(object) && object.getClass().isArray()) {
                criterion.addParam(Builder.VALUE, Arrays.toString((Object[]) object));
            } else {
                criterion.addParam(Builder.VALUE, String.valueOf(object));
            }
            Method[] declaredMethods = annotationType.getDeclaredMethods();
            for (Method m : declaredMethods) {
                Filler filler = m.getAnnotation(Filler.class);
                if (ObjectKit.isNotEmpty(filler)) {
                    Class<?> returnType = m.getReturnType();
                    Object invoke = m.invoke(annotation);
                    if (returnType.isArray()) {
                        criterion.addParam(filler.value(), Arrays.toString((Object[]) invoke));
                    } else {
                        criterion.addParam(filler.value(), invoke);
                    }
                }
            }
            Annotation[] parentAnnos = annotationType.getAnnotations();
            for (Annotation anno : parentAnnos) {
                if (isAnnotation(anno)) {
                    criterion.addParentProperty(build(anno, object));
                } else if (anno instanceof Array) {
                    criterion.setArray(true);
                } else if (anno instanceof Complex) {
                    criterion.setClazz(((Complex) anno).clazz());
                    criterion.setName(((Complex) anno).value());
                } else if (anno instanceof ValidEx) {
                    criterion.setException(((ValidEx) anno).value());
                }
            }
            if (ObjectKit.isEmpty(criterion.getClazz()) || StringKit.isEmpty(criterion.getName())) {
                Logger.warn(
                        false,
                        "Validate",
                        "Validation annotation parsing failed: annotation={}, reason=missingComplexMetadata",
                        annotationType.getName());
                throw new InternalException(
                        "Invalid validation annotation, missing Complex meta-annotation to specify validator:"
                                + annotationType.getName());
            }
            Logger.debug(
                    false,
                    "Validate",
                    "Validation criterion built: annotation={}, field={}, validator={}",
                    annotationType.getName(),
                    this.field,
                    criterion.getName());
            return criterion;
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            FAILURES.failed(Errors.Type.CONFIGURATION_FAILURE, e);
            Logger.warn(
                    false,
                    "Validate",
                    e,
                    "Validation annotation parsing failed: annotation={}, exception={}",
                    annotationType.getName(),
                    e.getClass().getSimpleName());
            throw new InternalException(
                    "Invalid validation annotation, missing common validation attributes:" + annotationType.getName(),
                    e);
        }
    }

}
