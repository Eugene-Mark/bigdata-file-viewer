package org.eugene.ui;

import com.google.gson.JsonParser;
import org.apache.orc.TypeDescription;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class SchemaFieldTest {
    private static List<SchemaField> parse(String json) {
        return SchemaField.fields(JsonParser.parseString(json));
    }

    @Test
    public void parquetSearchKeepsAncestorsAndExactColumnName() {
        var fields = parse("""
                {"type":"group","fields":[
                  {"name":"user.info","type":"group","fields":[
                    {"name":"id","type":"INT64"},
                    {"name":"city","type":"BINARY","logicalType":"STRING","repetition":"OPTIONAL"}]},
                  {"name":"timestamp","type":"INT64"}]}
                """);
        var matches = SchemaField.filter(fields, " CITY ");
        assertEquals(1, matches.size());
        assertEquals(1, matches.get(0).children().size());
        var city = matches.get(0).children().get(0);
        assertEquals("user.info", city.column());
        assertEquals("user.info.city", city.path());
        assertEquals("STRING?", city.type());
        assertEquals(matches, SchemaField.filter(fields, "info.city"));
        assertTrue(SchemaField.filter(fields, "country").isEmpty());
        assertEquals(2, fields.get(0).children().size());
        assertSame(fields, SchemaField.filter(fields, " "));
    }

    @Test
    public void avroNullableRecordAndCollections() {
        var fields = parse("""
                {"type":"record","name":"Order","fields":[
                  {"name":"items","type":["null",{"type":"array","items":{
                    "type":"record","name":"Item","fields":[{"name":"sku","type":"string"}]}}]},
                  {"name":"tags","type":{"type":"map","values":"long"}}]}
                """);
        assertEquals("array?", fields.get(0).type());
        var sku = fields.get(0).children().get(0).children().get(0);
        assertEquals("items.element.sku", sku.path());
        assertEquals("items", sku.column());
        assertEquals("long", fields.get(1).children().get(0).type());
    }

    @Test
    public void orcFieldsAreNamedByObjectKeys() {
        var fields = parse(TypeDescription.fromString(
                "struct<name:string,attrs:map<string,struct<count:int>>,list:array<double>>").toJson());
        assertEquals("name", fields.get(0).name());
        var count = fields.get(1).children().get(1).children().get(0);
        assertEquals("attrs.value.count", count.path());
        assertEquals("attrs", count.column());
        assertEquals("double", fields.get(2).children().get(0).type());
    }
}
