package org.eugene.persistent;

import org.eugene.model.CommonData;

import java.util.Collections;
import java.util.Map;

public class PhysicalDB{
    private static PhysicalDB instance = new PhysicalDB();
    private SqlliteWrapper sqlliteWrapper;
    CommonData commonData;

    private PhysicalDB(){
    }

    public void init(){
        sqlliteWrapper = new SqlliteWrapper();
        sqlliteWrapper.createNewDatabase("bdf.db");
    }

    public static PhysicalDB getInstance(){
        return instance;
    }

    public boolean persist(CommonData commonData){
        this.commonData = commonData;
        sqlliteWrapper.persistData(commonData);
        return true;
    }

    public Map<String,String> getAggregation(String columnName){
        if (commonData == null) {
            return Collections.emptyMap();
        }
        return sqlliteWrapper.getAggregations(commonData, columnName);
    }

    public Map<String, Integer> getProportion(String columnName){
        if (commonData == null) {
            return Collections.emptyMap();
        }
        return sqlliteWrapper.getProportion(commonData, columnName);
    }
}
