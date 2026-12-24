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
package org.miaixz.bus.base.service;

import java.io.Serializable;
import java.util.*;

import org.springframework.beans.factory.annotation.Autowired;

import org.miaixz.bus.base.mapper.SharedMapper;
import org.miaixz.bus.core.basic.entity.Audit;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.basic.entity.Entity;
import org.miaixz.bus.core.basic.entity.Result;
import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.data.id.ID;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.xyz.*;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.mapper.binding.condition.Condition;
import org.miaixz.bus.mapper.binding.condition.ConditionWrapper;
import org.miaixz.bus.mapper.binding.function.Fn;
import org.miaixz.bus.mapper.builder.GenericTypeResolver;
import org.miaixz.bus.mapper.criteria.Criterion;
import org.miaixz.bus.mapper.feature.paging.Page;
import org.miaixz.bus.mapper.feature.paging.PageContext;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.MapperFactory;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Abstract base implementation of {@link SharedService} providing standard CRUD functionality.
 * <p>
 * This class applies lifecycle defaults and reads shared fields by convention so the same CRUD logic can work with
 * different entity models. Conventional shared fields are {@code id}, {@code status}, {@code creator}, {@code created},
 * {@code modifier}, {@code modified}, {@code pageNo}, {@code pageSize}, and {@code orderBy}. The current user is read
 * from {@code x_user_id} or {@code X_USER_ID} when present.
 * </p>
 * <p>
 * It also keeps the service-layer distinction between two batch models:
 * </p>
 * <ul>
 * <li>Native batch SQL methods such as {@code insertBatch} and {@code insertUpBatch}, delegated to
 * {@code BatchMapper}.</li>
 * <li>List-oriented batch methods such as {@code insertList}, {@code update(List)} and {@code updateListSelective},
 * delegated to {@code ListMapper}.</li>
 * </ul>
 * <p>
 * Creation fields are preserved by mapping metadata. Standard updates refresh modification audit values, including
 * conditional and chained writes. Mapper-level exact assignments remain available for host-owned atomic operations.
 * </p>
 * <p>
 * If your business logic requires custom handling of lifecycle fields or batch strategy selection, override the
 * relevant methods in a concrete service.
 * </p>
 *
 * @param <T> the entity type
 * @param <I> the type of the primary key, must implement {@link Serializable}
 * @param <M> the mapper type, must extend {@link SharedMapper}
 * @author Kimi Liu
 */
public abstract class AbstractService<T, I extends Serializable, M extends SharedMapper<T, I>>
        implements SharedService<T, I> {

    /**
     * The underlying mapper instance for database interactions. Automatically injected by Spring.
     */
    @Autowired
    protected M mapper;

    /**
     * Constructs a new AbstractService instance.
     */
    public AbstractService() {
        // No initialization required.
    }

    /**
     * Persists a new entity with all fields.
     * <p>
     * Automatically populates common metadata (status, creator, create time) before insertion.
     * </p>
     *
     * @param entity the entity to insert
     * @return the number of affected rows
     */
    @Override
    public Integer insert(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service insert request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        this.setInsert(entity);
        int result = mapper.insert(entity);
        Logger.debug(
                false,
                "Base",
                "Service insert completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                result);
        return result;
    }

    /**
     * Persists a new entity, saving only non-null fields.
     * <p>
     * Automatically populates common metadata (status, creator, create time) before insertion.
     * </p>
     *
     * @param entity the entity to insert
     * @return the number of affected rows
     */
    @Override
    public Integer insertSelective(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service selective insert request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        this.setInsert(entity);
        int result = mapper.insertSelective(entity);
        Logger.debug(
                false,
                "Base",
                "Service selective insert completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                result);
        return result;
    }

    /**
     * Persists a list of entities using list-oriented batch insertion semantics.
     * <p>
     * Automatically populates common metadata (status, creator, create time) before insertion.
     * </p>
     *
     * @param list the list of entities to insert
     * @return the number of affected rows
     */
    @Override
    public Integer insertList(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service list insert request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(this::setInsert);
        }
        int result = mapper.insertList(list);
        Logger.debug(
                false,
                "Base",
                "Service list insert completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Persists a batch of entities, saving all fields for each entity.
     * <p>
     * Automatically populates common metadata (status, creator, create time) before insertion.
     * </p>
     *
     * @param list the list of entities to insert
     * @return the number of affected rows
     */
    @Override
    public Integer insertBatch(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service batch insert request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(this::setInsert);
        }
        int result = mapper.insertBatch(list);
        Logger.debug(
                false,
                "Base",
                "Service batch insert completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Batch insert or update (Upsert) operation.
     * <p>
     * Automatically populates common metadata (status, creator, create time, modifier, update time) before operation.
     * </p>
     *
     * @param list the list of entities to insert or update
     * @return the number of affected rows
     */
    @Override
    public Integer insertUpBatch(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service batch upsert request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(entity -> {
                this.setInsert(entity);
                this.setUpdate(entity);
            });
        }
        int result = mapper.insertUpBatch(list);
        Logger.debug(
                false,
                "Base",
                "Service batch upsert completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Persists a batch of entities, saving only non-null fields.
     * <p>
     * Automatically populates common metadata (status, creator, create time) before insertion.
     * </p>
     *
     * @param list the list of entities to insert
     * @return the number of affected rows
     */
    @Override
    public Integer insertSelectiveBatch(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service selective batch insert request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(this::setInsert);
        }
        int result = mapper.insertSelectiveBatch(list);
        Logger.debug(
                false,
                "Base",
                "Service selective batch insert completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Updates all updatable fields of an existing entity.
     * <p>
     * Automatically updates modification metadata (modifier, update time) before execution.
     * </p>
     *
     * @param entity the entity to update
     * @return the number of affected rows
     */
    @Override
    public Integer update(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service update request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        this.setUpdate(entity);
        int result = mapper.updateByPrimaryKey(entity);
        Logger.debug(
                false,
                "Base",
                "Service update completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                result);
        return result;
    }

    /**
     * Updates a list of entities using list-oriented batch update semantics.
     * <p>
     * Automatically updates modification metadata (modifier, update time) before execution.
     * </p>
     *
     * @param list the list of entities to update
     * @return the number of affected rows
     */
    @Override
    public Integer update(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service list update request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(this::setUpdate);
        }
        int result = mapper.updateList(list);
        Logger.debug(
                false,
                "Base",
                "Service list update completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Updates an existing entity, forcing updates on specified fields.
     * <p>
     * Includes current modification metadata even when the selected business fields do not include it. Read-only mapped
     * fields cannot be explicitly selected for assignment.
     * </p>
     *
     * @param entity the entity to update
     * @param fields the specific fields to force update
     * @return the number of affected rows
     */
    @Override
    public Integer update(T entity, Fn<T, Object>... fields) {
        Assert.notEmpty(fields, "Update fields cannot be empty");
        Logger.debug(
                true,
                "Base",
                "Service forced-field update request received: serviceType={}, entityType={}, fieldCount={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                fields == null ? 0 : fields.length);
        this.setUpdate(entity);
        int result = mapper.updateForFieldListByPrimaryKey(entity, auditedFields(entity, fields));
        Logger.debug(
                false,
                "Base",
                "Service forced-field update completed: serviceType={}, entityType={}, fieldCount={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                fields == null ? 0 : fields.length,
                result);
        return result;
    }

    /**
     * Updates an existing entity, only modifying fields that are non-null.
     * <p>
     * Includes current modification metadata even when the selected business fields do not include it. Read-only mapped
     * fields cannot be explicitly selected for assignment.
     * </p>
     *
     * @param entity the entity to update
     * @return the number of affected rows
     */
    @Override
    public Integer updateSelective(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service selective update request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        this.setUpdate(entity);
        int result = mapper.updateByPrimaryKeySelective(entity);
        Logger.debug(
                false,
                "Base",
                "Service selective update completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                result);
        return result;
    }

    /**
     * Updates an existing entity, only modifying non-null fields, while forcing updates on additional specified fields.
     * <p>
     * Includes current modification metadata even when the selected business fields do not include it. Read-only mapped
     * fields cannot be explicitly selected for assignment.
     * </p>
     *
     * @param entity the entity to update
     * @param fields the additional fields to force update
     * @return the number of affected rows
     */
    @Override
    public Integer updateSelective(T entity, Fn<T, Object>... fields) {
        Logger.debug(
                true,
                "Base",
                "Service selective forced-field update request received: serviceType={}, entityType={}, fieldCount={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                fields == null ? 0 : fields.length);
        this.setUpdate(entity);
        int result = mapper.updateByPrimaryKeySelectiveWithForceFields(entity, auditedFields(entity, fields));
        Logger.debug(
                false,
                "Base",
                "Service selective forced-field update completed: serviceType={}, entityType={}, fieldCount={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                fields == null ? 0 : fields.length,
                result);
        return result;
    }

    /**
     * Updates a list of entities using list-oriented selective batch update semantics.
     * <p>
     * Automatically updates modification metadata (modifier, update time) before execution.
     * </p>
     *
     * @param list the list of entities to update
     * @return the number of affected rows
     */
    @Override
    public Integer updateListSelective(List<T> list) {
        Logger.debug(
                true,
                "Base",
                "Service selective list update request received: serviceType={}, entityType={}, batchSize={}",
                this.getClass().getSimpleName(),
                list == null || list.isEmpty() || list.get(0) == null ? null : list.get(0).getClass().getSimpleName(),
                list == null ? 0 : list.size());
        if (list != null && !list.isEmpty()) {
            list.forEach(this::setUpdate);
        }
        int result = mapper.updateListSelective(list);
        Logger.debug(
                false,
                "Base",
                "Service selective list update completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                result);
        return result;
    }

    /**
     * Saves the entity: inserts if primary key is missing, otherwise updates (all fields).
     *
     * @param entity the entity to insert or update
     * @return the number of affected rows
     */
    @Override
    public Integer insertOrUpdate(T entity) {
        if (this.pkHasValue(entity)) {
            return this.update(entity);
        } else {
            return this.insert(entity);
        }
    }

    /**
     * Saves the entity: inserts if primary key is missing, otherwise updates (selective fields).
     *
     * @param entity the entity to insert or update
     * @return the number of affected rows
     */
    @Override
    public Integer insertOrUpdateSelective(T entity) {
        if (this.pkHasValue(entity)) {
            return this.updateSelective(entity);
        } else {
            return this.insertSelective(entity);
        }
    }

    /**
     * Performs a logical deletion.
     * <p>
     * Sets the entity's status to {@link Consts#MINUS_ONE} (Deleted), updates the modification metadata, and persists
     * the change.
     * </p>
     *
     * @param entity the entity to logically delete
     * @return the number of affected rows
     */
    @Override
    public Integer remove(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service logical remove request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        this.setRemove(entity);
        int total = mapper.updateForFieldListByPrimaryKey(entity, removalFields(entity));
        Logger.debug(
                false,
                "Base",
                "Service logical remove completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Logically removes records matching the supplied condition through the removal lifecycle hook. Writes only the
     * logical status and mapped modification audit fields, retaining the original query and concurrency predicates
     * without changing the caller's assignments.
     *
     * @param entity    the source of the removal status and current operator metadata
     * @param condition the target and concurrency conditions
     * @return the number of affected records, including zero when the conditions no longer match
     */
    @Override
    public Integer remove(T entity, Condition<T> condition) {
        Condition<T> command = writeCondition(condition);
        this.setRemove(entity);
        command.getSetValues().clear();
        for (ColumnMeta column : removalFields(entity).columns()) {
            command.getSetValues()
                    .add(new Criterion(column.column(), getFieldValue(entity, column.property()), column));
        }
        return mapper.updateByConditionSetValues(command);
    }

    /**
     * Performs a physical deletion of the entity from the database.
     *
     * @param entity the entity to delete
     * @return the number of deleted records
     */
    @Override
    public Integer delete(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service delete request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        int total = mapper.delete(entity);
        Logger.debug(
                false,
                "Base",
                "Service delete completed: serviceType={}, entityType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Physically deletes an entity by its primary key.
     *
     * @param id the primary key
     * @return the number of deleted records
     */
    @Override
    public Integer deleteById(I id) {
        Logger.debug(
                true,
                "Base",
                "Service delete-by-id request received: serviceType={}, idProvided={}",
                this.getClass().getSimpleName(),
                id != null);
        int total = mapper.deleteByPrimaryKey(id);
        Logger.debug(
                false,
                "Base",
                "Service delete-by-id completed: serviceType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Physically deletes entities by a collection of primary keys.
     * <p>
     * The primary key is read from the entity's conventional {@code id} field.
     * </p>
     *
     * @param ids the collection of primary keys
     * @return the number of deleted records
     */
    @Override
    public Integer deleteByIds(Collection<I> ids) {
        Logger.debug(
                true,
                "Base",
                "Service batch delete-by-ids request received: serviceType={}, batchSize={}",
                this.getClass().getSimpleName(),
                ids == null ? 0 : ids.size());
        int total = this.deleteByFieldList(entity -> CastKit.cast(getFieldValue(entity, "id")), ids);
        Logger.debug(
                false,
                "Base",
                "Service batch delete-by-ids completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                ids == null ? 0 : ids.size(),
                total);
        return total;
    }

    /**
     * Physically deletes entities that match a list of values for a specific field.
     *
     * @param field          the field to match against
     * @param fieldValueList the collection of field values
     * @param <F>            the type of the field value
     * @return the number of deleted records
     */
    @Override
    public <F> Integer deleteByFieldList(Fn<T, F> field, Collection<F> fieldValueList) {
        Logger.debug(
                true,
                "Base",
                "Service field-list delete request received: serviceType={}, batchSize={}",
                this.getClass().getSimpleName(),
                fieldValueList == null ? 0 : fieldValueList.size());
        int total = mapper.deleteByFieldList(field, fieldValueList);
        Logger.debug(
                false,
                "Base",
                "Service field-list delete completed: serviceType={}, batchSize={}, affectedRows={}",
                this.getClass().getSimpleName(),
                fieldValueList == null ? 0 : fieldValueList.size(),
                total);
        return total;
    }

    /**
     * Retrieves a single entity by its primary key.
     *
     * @param id the primary key
     * @return the found entity, or null if not found
     */
    @Override
    public T selectById(I id) {
        Logger.debug(
                true,
                "Base",
                "Service select-by-id request received: serviceType={}, idProvided={}",
                this.getClass().getSimpleName(),
                id != null);
        T result = mapper.selectByPrimaryKey(id);
        Logger.debug(
                false,
                "Base",
                "Service select-by-id completed: serviceType={}, found={}, resultType={}",
                this.getClass().getSimpleName(),
                ObjectKit.isNotEmpty(result),
                result == null ? null : result.getClass().getSimpleName());
        return result;
    }

    /**
     * Retrieves a single entity matching the properties set in the provided entity object.
     *
     * @param entity the entity acting as a query prototype
     * @return the found entity, or null if not found
     */
    @Override
    public T selectOne(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service select-one request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        T result = mapper.selectOne(entity);
        Logger.debug(
                false,
                "Base",
                "Service select-one completed: serviceType={}, entityType={}, found={}, resultType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                ObjectKit.isNotEmpty(result),
                result == null ? null : result.getClass().getSimpleName());
        return result;
    }

    /**
     * Retrieves a list of entities matching the properties set in the provided entity object.
     *
     * @param entity the entity acting as a query prototype
     * @return a list of matching entities
     */
    @Override
    public List<T> selectList(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service select-list request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        List<T> list = mapper.selectList(entity);
        Logger.debug(
                false,
                "Base",
                "Service select-list completed: serviceType={}, entityType={}, rowCount={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                list == null ? 0 : list.size());
        return list;
    }

    /**
     * Retrieves a list of entities where the specified field matches any value in the provided collection.
     *
     * @param field          the field to query
     * @param fieldValueList the collection of values to match
     * @param <F>            the type of the field value
     * @return a list of matching entities
     */
    @Override
    public <F> List<T> selectByFieldList(Fn<T, F> field, Collection<F> fieldValueList) {
        Logger.debug(
                true,
                "Base",
                "Service field-list select request received: serviceType={}, batchSize={}",
                this.getClass().getSimpleName(),
                fieldValueList == null ? 0 : fieldValueList.size());
        List<T> list = mapper.selectByFieldList(field, fieldValueList);
        Logger.debug(
                false,
                "Base",
                "Service field-list select completed: serviceType={}, batchSize={}, rowCount={}",
                this.getClass().getSimpleName(),
                fieldValueList == null ? 0 : fieldValueList.size(),
                list == null ? 0 : list.size());
        return list;
    }

    /**
     * Retrieves all records from the table.
     *
     * @return a list of all entities
     */
    @Override
    public List<T> selectAll() {
        Logger.debug(
                true,
                "Base",
                "Service select-all request received: serviceType={}",
                this.getClass().getSimpleName());
        List<T> list = mapper.selectList(null);
        Logger.debug(
                false,
                "Base",
                "Service select-all completed: serviceType={}, rowCount={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size());
        return list;
    }

    /**
     * Counts the number of records matching the properties set in the provided entity object.
     *
     * @param entity the entity acting as a query prototype
     * @return the count of matching records
     */
    @Override
    public long count(T entity) {
        Logger.debug(
                true,
                "Base",
                "Service count request received: serviceType={}, entityType={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName());
        long total = mapper.selectCount(entity);
        Logger.debug(
                false,
                "Base",
                "Service count completed: serviceType={}, entityType={}, total={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Creates and returns a new {@link Condition} instance for building complex queries.
     *
     * @return a new Condition object
     */
    @Override
    public Condition<T> condition() {
        return SharedService.super.condition();
    }

    /**
     * Deletes records matching the provided {@link Condition}.
     *
     * @param condition the query condition
     * @return the number of deleted records
     */
    @Override
    public Integer delete(Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional delete request received: serviceType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                condition != null);
        int total = mapper.deleteByCondition(condition);
        Logger.debug(
                false,
                "Base",
                "Service conditional delete completed: serviceType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Updates all updatable fields of records matching the unchanged {@link Condition}.
     *
     * @param entity    the source of the new values
     * @param condition the condition defining which records to update
     * @return the number of updated records
     */
    @Override
    public Integer update(T entity, Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional update request received: serviceType={}, entityType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                condition != null);
        this.setUpdate(entity);
        int total = mapper.updateByCondition(entity, condition);
        Logger.debug(
                false,
                "Base",
                "Service conditional update completed: serviceType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Updates records matching the {@link Condition} with values from the provided entity (updates only non-null
     * fields).
     *
     * @param entity    the source of the new values
     * @param condition the condition defining which records to update
     * @return the number of updated records
     */
    @Override
    public Integer updateSelective(T entity, Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service selective conditional update request received: serviceType={}, entityType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                condition != null);
        this.setUpdate(entity);
        int total = mapper.updateByConditionSelective(entity, condition);
        Logger.debug(
                false,
                "Base",
                "Service selective conditional update completed: serviceType={}, affectedRows={}",
                this.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Updates explicit condition assignments through the update lifecycle hook. Copies the assignments, rejects
     * read-only mapped targets, and fills missing modification assignments without requiring a business entity
     * constructor or changing the original query or concurrency predicates. Explicit assignments retain precedence over
     * automatic audit defaults.
     *
     * @param condition the requested assignments and target or concurrency conditions
     * @return the number of affected records, including zero when the conditions no longer match
     * @throws IllegalArgumentException when the condition is null, its assignments are empty, or an assignment targets
     *                                  a read-only mapped column
     * @throws IllegalStateException    when the concrete service entity type cannot be resolved
     */
    @Override
    public Integer update(Condition<T> condition) {
        Condition<T> command = writeCondition(condition);
        Assert.notEmpty(command.getSetValues(), "Condition assignments cannot be empty");
        Class<T> type = entityClass();
        TableMeta table = MapperFactory.of(type);
        for (ColumnMeta column : table.columns()) {
            if (!column.updatable() && command.assigns(column)) {
                throw new IllegalArgumentException("Column is not updatable: " + column.property());
            }
        }
        T audit = ReflectKit.getConstructor(type) == null ? null : ReflectKit.newInstance(type);
        this.setUpdate(audit);
        for (ColumnMeta column : table.updateColumns()) {
            if (!command.assigns(column)) {
                if (Audit.Fields.modified.equals(column.property())) {
                    Object value = audit == null ? DateKit.current() : getFieldValue(audit, column.property());
                    command.getSetValues().add(new Criterion(column.column(), value, column));
                } else if (Audit.Fields.modifier.equals(column.property())) {
                    Object value = audit == null ? String.valueOf(Normal.__1) : getFieldValue(audit, column.property());
                    command.getSetValues().add(new Criterion(column.column(), value, column));
                }
            }
        }
        return mapper.updateByConditionSetValues(command);
    }

    /**
     * Retrieves a single entity matching the provided {@link Condition}.
     *
     * @param condition the query condition
     * @return the found entity, or null if not found
     */
    @Override
    public T selectOne(Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional select-one request received: serviceType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                condition != null);
        T result = mapper.selectOneByCondition(condition);
        Logger.debug(
                false,
                "Base",
                "Service conditional select-one completed: serviceType={}, found={}, resultType={}",
                this.getClass().getSimpleName(),
                ObjectKit.isNotEmpty(result),
                result == null ? null : result.getClass().getSimpleName());
        return result;
    }

    /**
     * Retrieves the first entity matching the provided {@link Condition}.
     *
     * @param condition the query condition
     * @return the first matching entity, or null if none found
     */
    @Override
    public T selectFirst(Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional select-first request received: serviceType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                condition != null);
        List<T> list = PageContext.of(1, 1, false).doSelect(() -> mapper.selectByCondition(condition));
        T result = (list == null || list.isEmpty()) ? null : list.get(0);
        Logger.debug(
                false,
                "Base",
                "Service conditional select-first completed: serviceType={}, rowCount={}, found={}, resultType={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size(),
                ObjectKit.isNotEmpty(result),
                result == null ? null : result.getClass().getSimpleName());
        return result;
    }

    /**
     * Retrieves a list of entities matching the provided {@link Condition}.
     *
     * @param condition the query condition
     * @return a list of matching entities
     */
    @Override
    public List<T> selectList(Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional select-list request received: serviceType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                condition != null);
        List<T> list = mapper.selectByCondition(condition);
        Logger.debug(
                false,
                "Base",
                "Service conditional select-list completed: serviceType={}, rowCount={}",
                this.getClass().getSimpleName(),
                list == null ? 0 : list.size());
        return list;
    }

    /**
     * Counts the number of records matching the provided {@link Condition}.
     *
     * @param condition the query condition
     * @return the total count of matching records
     */
    @Override
    public long count(Condition<T> condition) {
        Logger.debug(
                true,
                "Base",
                "Service conditional count request received: serviceType={}, conditionProvided={}",
                this.getClass().getSimpleName(),
                condition != null);
        long total = mapper.countByCondition(condition);
        Logger.debug(
                false,
                "Base",
                "Service conditional count completed: serviceType={}, total={}",
                this.getClass().getSimpleName(),
                total);
        return total;
    }

    /**
     * Checks if the primary key of the provided entity is populated.
     * <p>
     * This uses the framework's conventional {@code id} field to read the identifier value.
     * </p>
     *
     * @param entity the entity to check
     * @return true if the primary key is not null, false otherwise
     */
    @Override
    public boolean pkHasValue(T entity) {
        return hasFieldValue(entity, "id");
    }

    /**
     * Performs a paginated query based on the parameters within the entity.
     * <p>
     * This method initializes the {@link PageContext} using the entity's conventional {@code pageNo}, {@code pageSize}
     * and {@code orderBy} fields, then delegates to the mapper.
     * </p>
     *
     * @param entity the entity containing pagination and sorting parameters
     * @return a {@link Result} containing the list of records and total count
     */
    @Override
    public Result<T> page(T entity) {
        Integer pageNo = CastKit.cast(getFieldValue(entity, "pageNo"));
        Integer pageSize = CastKit.cast(getFieldValue(entity, "pageSize"));
        Logger.debug(
                true,
                "Base",
                "Service page request received: serviceType={}, entityType={}, pageNo={}, pageSize={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                pageNo,
                pageSize);
        PageContext.of(pageNo, pageSize);
        String orderBy = CastKit.cast(getFieldValue(entity, "orderBy"));
        if (StringKit.isNotEmpty(orderBy)) {
            PageContext.orderBy(orderBy);
        }
        Page<T> list = (Page<T>) mapper.selectList(entity);
        Result<T> result = Result.<T>builder().rows(list.getResult()).total(list.getTotal()).build();
        Logger.debug(
                false,
                "Base",
                "Service page completed: serviceType={}, entityType={}, pageNo={}, pageSize={}, orderByPresent={}, total={}, rowCount={}",
                this.getClass().getSimpleName(),
                entity == null ? null : entity.getClass().getSimpleName(),
                pageNo,
                pageSize,
                StringKit.isNotEmpty(orderBy),
                result.getTotal(),
                result.getRows() == null ? 0 : result.getRows().size());
        return result;
    }

    /**
     * Returns a new {@link ConditionWrapper} whose write terminals delegate to this service and its lifecycle hooks.
     *
     * @return a new ConditionWrapper instance
     */
    @Override
    public ConditionWrapper<T, I> wrapper() {
        return mapper.wrapper().writes(this::update, this::updateSelective, this::update, this::delete);
    }

    /**
     * Resolves the declared entity type, including parameterized intermediate services and Spring subclasses.
     *
     * @return concrete mapped entity class
     * @throws IllegalStateException when the service does not declare a resolvable entity type
     */
    protected Class<T> entityClass() {
        Class<?> type = GenericTypeResolver.resolveTypeToClass(
                GenericTypeResolver
                        .resolveType(AbstractService.class.getTypeParameters()[0], getClass(), AbstractService.class));
        if (type == null || type == Object.class) {
            throw new IllegalStateException("Cannot resolve the service entity type: " + getClass().getName());
        }
        return CastKit.cast(type);
    }

    /**
     * Keeps selected business fields and includes mapped modification fields without accepting read-only assignments.
     *
     * @param entity source entity
     * @param fields explicitly selected fields
     * @return mapped update fields including modification metadata
     */
    private Fn.FnArray<T> auditedFields(T entity, Fn<T, Object>[] fields) {
        Assert.notNull(entity, "Entity cannot be null");
        Assert.notNull(fields, "Fields cannot be null");
        Class<T> type = entityClass();
        Set<String> selected = new LinkedHashSet<>();
        if (fields != null && fields.length > 0) {
            selected.addAll(Fn.of(type, fields).fieldNames());
        }
        TableMeta table = MapperFactory.of(type);
        for (ColumnMeta column : table.columns()) {
            if (selected.contains(column.property()) && !column.updatable()) {
                throw new IllegalArgumentException("Column is not updatable: " + column.property());
            }
            if (column.updatable()
                    && Set.of(Audit.Fields.modifier, Audit.Fields.modified).contains(column.property())) {
                selected.add(column.property());
            }
        }
        return Fn.of(type, selected.toArray(String[]::new));
    }

    /**
     * Restricts logical removal to the conventional status and mapped modification fields.
     *
     * @param entity entity whose logical removal values have been prepared
     * @return the exact logical-removal field selection
     * @throws IllegalArgumentException when the entity has no updatable conventional logical status
     */
    private Fn.FnArray<T> removalFields(T entity) {
        Assert.notNull(entity, "Entity cannot be null");
        TableMeta table = MapperFactory.of(entityClass());
        if (table.updateColumns().stream().noneMatch(column -> Audit.Fields.status.equals(column.property()))) {
            throw new IllegalArgumentException("Logical removal requires an updatable status field");
        }
        String[] fields = table.updateColumns().stream()
                .filter(
                        column -> Set.of(Audit.Fields.status, Audit.Fields.modifier, Audit.Fields.modified)
                                .contains(column.property()))
                .map(ColumnMeta::property).toArray(String[]::new);
        return Fn.of(entityClass(), fields);
    }

    /**
     * Copies update assignments while retaining the original target conditions and concurrency values.
     *
     * @param condition caller-owned condition
     * @return independent assignment list sharing unchanged query predicates
     */
    private Condition<T> writeCondition(Condition<T> condition) {
        Assert.notNull(condition, "Condition cannot be null");
        Condition<T> command = new Condition<>();
        BeanKit.copyProperties(condition, command);
        command.setSetValues(new ArrayList<>(condition.getSetValues()));
        return command;
    }

    /**
     * Applies insert-time defaults and returns the conventional {@code id} field.
     *
     * @param entity the entity to process
     * @return the ID of the entity
     */
    protected I setInsert(T entity) {
        if (entity == null) {
            return null;
        }
        long now = DateKit.current();
        String userId = null;
        if (!hasFieldValue(entity, "id")) {
            setFieldValue(entity, "id", ID.objectId());
        }
        if (!hasFieldValue(entity, Audit.Fields.status)) {
            setFieldValue(entity, Audit.Fields.status, Consts.ONE);
        }
        if (!hasFieldValue(entity, Audit.Fields.creator)) {
            userId = operatorId(entity);
            setFieldValue(entity, Audit.Fields.creator, userId);
        }
        setFieldValue(entity, Audit.Fields.created, now);
        if (!hasFieldValue(entity, Audit.Fields.modifier)) {
            if (userId == null) {
                userId = operatorId(entity);
            }
            setFieldValue(entity, Audit.Fields.modifier, userId);
        }
        setFieldValue(entity, Audit.Fields.modified, now);
        return CastKit.cast(getFieldValue(entity, "id"));
    }

    /**
     * Refreshes the modification timestamp and current operator without changing creation fields.
     * <p>
     * Assignment-only updates reuse a no-argument entity context when available. Otherwise this hook receives
     * {@code null} for lifecycle validation and {@link #update(Condition)} fills missing audit assignments directly.
     * Overrides handling entities without no-argument constructors can customize that condition-based update entry.
     *
     * @param entity the entity to process, or {@code null} for an assignment-only update
     */
    protected void setUpdate(T entity) {
        if (entity == null) {
            return;
        }
        if (FieldKit.hasField(entity.getClass(), Audit.Fields.modified)) {
            setFieldValue(entity, Audit.Fields.modified, DateKit.current());
        }
        if (FieldKit.hasField(entity.getClass(), Audit.Fields.modifier)) {
            setFieldValue(entity, Audit.Fields.modifier, operatorId(entity));
        }
    }

    /**
     * Marks the entity as logically removed and delegates modification auditing to the update lifecycle hook.
     *
     * @param entity the entity to process
     */
    protected void setRemove(T entity) {
        if (entity == null) {
            return;
        }
        setFieldValue(entity, Audit.Fields.status, Consts.MINUS_ONE);
        this.setUpdate(entity);
    }

    /**
     * Resolves the current operator identifier from the entity.
     *
     * @param entity the entity to inspect
     * @return the current operator identifier
     */
    protected String operatorId(T entity) {
        Object userId = firstFieldValue(entity, Authorize.Fields.x_user_id, "X_User_Id", "X_USER_ID");
        return ObjectKit.isEmpty(userId) ? String.valueOf(Normal.__1) : String.valueOf(userId);
    }

    /**
     * Returns whether a conventional field exists and has a non-empty value.
     *
     * @param entity the entity to inspect
     * @param field  the conventional field name
     * @return {@code true} when the field has a value
     */
    protected boolean hasFieldValue(T entity, String field) {
        return !ObjectKit.isEmpty(getFieldValue(entity, field));
    }

    /**
     * Reads a field value when the field exists.
     *
     * @param entity the entity to inspect
     * @param field  the field name
     * @return the field value, or {@code null} when absent
     */
    protected Object getFieldValue(T entity, String field) {
        if (entity == null || StringKit.isEmpty(field)) {
            return null;
        }
        if (entity instanceof Entity baseEntity) {
            return baseEntity.getValue(entity, field);
        }
        if (!FieldKit.hasField(entity.getClass(), field)) {
            return null;
        }
        return FieldKit.getFieldValue(entity, field);
    }

    /**
     * Writes a required conventional field value.
     *
     * @param entity the entity to update
     * @param field  the field name
     * @param value  the field value
     */
    protected void setFieldValue(T entity, String field, Object value) {
        if (entity == null || StringKit.isEmpty(field)) {
            return;
        }
        if (entity instanceof Entity baseEntity) {
            baseEntity.setValue(entity, new String[] { field }, new Object[] { value });
            return;
        }
        if (!FieldKit.hasField(entity.getClass(), field)) {
            throw new IllegalStateException(
                    StringKit.format("Missing field {} on {}", field, entity.getClass().getName()));
        }
        FieldKit.setFieldValue(entity, field, value);
    }

    /**
     * Reads the first available conventional field value.
     *
     * @param entity the entity to inspect
     * @param fields candidate field names
     * @return the first matching field value
     */
    private Object firstFieldValue(T entity, String... fields) {
        if (fields == null || fields.length == 0) {
            return null;
        }
        for (String field : fields) {
            Object value = getFieldValue(entity, field);
            if (!ObjectKit.isEmpty(value)) {
                return value;
            }
        }
        return null;
    }

}
