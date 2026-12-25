/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.data.dsl

import android.content.Context
import com.tommihirvonen.exifnotes.data.constants.KEY_COUNT
import com.tommihirvonen.exifnotes.data.constants.KEY_ROLL_ARCHIVED
import com.tommihirvonen.exifnotes.data.constants.KEY_ROLL_FAVORITE
import com.tommihirvonen.exifnotes.data.constants.KEY_ROLL_ID
import com.tommihirvonen.exifnotes.data.constants.KEY_ROLLNAME
import com.tommihirvonen.exifnotes.data.constants.TABLE_FRAMES
import com.tommihirvonen.exifnotes.data.constants.TABLE_ROLLS
import com.tommihirvonen.exifnotes.database.fixtures.DatabaseTestFixture
import com.tommihirvonen.exifnotes.database.fixtures.TestEntities
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QueryDslTest {
    private lateinit var context: Context
    private var fixture: DatabaseTestFixture? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
    }

    @After
    fun tearDown() {
        fixture?.close()
        context.deleteDatabase("filmnotes.db")
    }

    @Test
    fun predicate_query_keeps_operators_and_arguments_separate() {
        val query = tableReference().where {
            KEY_ROLL_ARCHIVED eq 0
            KEY_ROLL_FAVORITE gt 0
        }.select(KEY_ROLLNAME)

        assertEquals("($KEY_ROLL_ARCHIVED = ? and $KEY_ROLL_FAVORITE > ?)", query.filter?.first)
        assertEquals(listOf("0", "0"), query.filter?.second)
        assertEquals(listOf(KEY_ROLLNAME), query.columns)
    }

    @Test
    fun null_predicates_and_ordering_generate_expected_query_parts() {
        val query = tableReference()
            .where { "optional".isNull(); "present".isNotNull() }
            .orderBy { KEY_ROLLNAME.asc().ignoreCase(); KEY_ROLL_ID.desc() }

        assertEquals("(optional is null and present is not null)", query.filter?.first)
        assertEquals(emptyList<String>(), query.filter?.second)
        assertEquals("$KEY_ROLLNAME collate nocase asc, $KEY_ROLL_ID  desc", query.orderBy)
    }

    @Test
    fun subquery_expression_carries_nested_bindings_in_order() {
        val query = tableReference().where {
            KEY_ROLL_ID `in` {
                from(TABLE_FRAMES).select(KEY_ROLL_ID).where { KEY_COUNT gt 3 }
            }
            KEY_ROLL_ARCHIVED eq 0
        }

        val filter = query.filter!!
        assertTrue(filter.first.contains("$KEY_ROLL_ID in ("))
        assertTrue(filter.first.contains("select $KEY_ROLL_ID"))
        assertTrue(filter.first.contains("$KEY_COUNT > ?"))
        assertEquals(listOf("3", "0"), filter.second)
    }

    @Test
    fun sqlite_executes_bound_filters_ordering_aggregates_and_subqueries() {
        val fixture = createFixture()
        val activeA = fixture.rollRepository.addRoll(
            TestEntities.roll(name = "Beta", archived = false, favorite = true)
        )
        fixture.rollRepository.addRoll(
            TestEntities.roll(name = "Alpha", archived = false, favorite = false)
        )
        val archived = fixture.rollRepository.addRoll(
            TestEntities.roll(name = "Gamma", archived = true, favorite = true)
        )
        fixture.frameRepository.addFrame(TestEntities.frame(rollId = activeA.id, count = 4))
        fixture.frameRepository.addFrame(TestEntities.frame(rollId = archived.id, count = 1))

        val filteredNames = fixture.database.from(TABLE_ROLLS)
            .where { KEY_ROLL_ARCHIVED eq 0; KEY_ROLL_FAVORITE gt 0 }
            .select(KEY_ROLLNAME)
            .orderBy { KEY_ROLLNAME.asc() }
            .map { it.getString(0) }
        assertEquals(listOf("Beta"), filteredNames)

        val frameBearingRolls = fixture.database.from(TABLE_ROLLS).where {
            KEY_ROLL_ID `in` {
                from(TABLE_FRAMES).select(KEY_ROLL_ID).where { KEY_COUNT gt 2 }
            }
        }.select(KEY_ROLLNAME).map { it.getString(0) }
        assertEquals(listOf("Beta"), frameBearingRolls)

        val rollCountsByArchiveState = fixture.database.from(TABLE_ROLLS)
            .select(KEY_ROLL_ARCHIVED, "count(*)")
            .groupBy(KEY_ROLL_ARCHIVED)
            .map { it.getInt(0) to it.getInt(1) }
        assertEquals(setOf(0 to 2, 1 to 1), rollCountsByArchiveState.toSet())

        val archiveStatesWithMultipleRolls = fixture.database.from(TABLE_ROLLS)
            .select(KEY_ROLL_ARCHIVED, "count(*)")
            .groupBy(KEY_ROLL_ARCHIVED)
            .having("count(*) > 1")
            .map { it.getInt(0) }
        assertEquals(listOf(0), archiveStatesWithMultipleRolls)

        assertTrue(fixture.database.from(TABLE_ROLLS).where { KEY_ROLL_ID eq activeA.id }.exists())
        assertFalse(fixture.database.from(TABLE_ROLLS).where { KEY_ROLL_ID eq -1L }.exists())
        assertEquals(3, fixture.database.from(TABLE_ROLLS).count())
        assertNull(fixture.database.from(TABLE_ROLLS).where { KEY_ROLL_ID eq -1L }
            .firstOrNull { it.getString(KEY_ROLLNAME) })
    }

    private fun tableReference(): TableReference = createFixture().database.from(TABLE_ROLLS)

    private fun createFixture(): DatabaseTestFixture = DatabaseTestFixture(context).also { fixture = it }
}
