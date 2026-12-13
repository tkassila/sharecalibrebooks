module com.metait.sharercalibrebooks {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.sql;
    requires java.net.http;
    requires io.javalin;
    requires com.fasterxml.jackson.databind;
    requires com.fasterxml.jackson.datatype.jsr310;
    requires org.xerial.sqlitejdbc;
    requires org.slf4j;

    opens com.metait.sharercalibrebooks to javafx.fxml;
    opens com.metait.sharercalibrebooks.ui to javafx.fxml, javafx.base;
    opens com.metait.sharercalibrebooks.config to com.fasterxml.jackson.databind;
    opens com.metait.sharercalibrebooks.model to com.fasterxml.jackson.databind, javafx.base;
    opens com.metait.sharercalibrebooks.model.api to com.fasterxml.jackson.databind;

    exports com.metait.sharercalibrebooks;
    exports com.metait.sharercalibrebooks.config;
    exports com.metait.sharercalibrebooks.i18n;
    exports com.metait.sharercalibrebooks.model;
    exports com.metait.sharercalibrebooks.model.api;
    exports com.metait.sharercalibrebooks.repository;
    exports com.metait.sharercalibrebooks.service;
    exports com.metait.sharercalibrebooks.server;
    exports com.metait.sharercalibrebooks.ui;
}
