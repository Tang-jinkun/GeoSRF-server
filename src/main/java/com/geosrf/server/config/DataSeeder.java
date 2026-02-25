package com.geosrf.server.config;

import com.geosrf.server.model.Model;
import com.geosrf.server.model.ModelParameter;
import com.geosrf.server.model.ModelRepository;
import com.geosrf.server.user.User;
import com.geosrf.server.user.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class DataSeeder {
  @Bean
  CommandLineRunner seed(UserRepository users, PasswordEncoder encoder, ModelRepository models) {
    return args -> {
      if (users.findByEmail("admin@example.com").isEmpty()) {
        User u = new User();
        u.setEmail("admin@example.com");
        u.setName("Admin User");
        u.setPasswordHash(encoder.encode("password123"));
        users.save(u);
      }

      if (models.count() == 0) {
          Model investCarbon = new Model();
          investCarbon.setName("InVEST Carbon Storage and Sequestration");
          investCarbon.setDescription("Estimates carbon storage and sequestration based on land use maps and carbon pool data.");
          investCarbon.setCategory("Ecosystem Services");
          investCarbon.setVersion("3.14.0");
          investCarbon.setProvider("Natural Capital Project");

          List<ModelParameter> params = new ArrayList<>();

          ModelParameter p1 = new ModelParameter();
          p1.setName("workspace_dir");
          p1.setDisplayName("Workspace Directory");
          p1.setDescription("Directory where model results will be written.");
          p1.setType("directory");
          p1.setRequired(true);
          p1.setModel(investCarbon);
          params.add(p1);

          ModelParameter p2 = new ModelParameter();
          p2.setName("lulc_cur_path");
          p2.setDisplayName("Current Land Use/Land Cover");
          p2.setDescription("Map of land use/land cover codes.");
          p2.setType("file");
          p2.setRequired(true);
          p2.setModel(investCarbon);
          params.add(p2);

          ModelParameter p3 = new ModelParameter();
          p3.setName("carbon_pools_path");
          p3.setDisplayName("Carbon Pools");
          p3.setDescription("Table of carbon pool values for each LULC code.");
          p3.setType("file");
          p3.setRequired(true);
          p3.setModel(investCarbon);
          params.add(p3);

          ModelParameter p4 = new ModelParameter();
          p4.setName("do_valuation");
          p4.setDisplayName("Run Valuation");
          p4.setDescription("Calculate net present value of sequestered carbon.");
          p4.setType("boolean");
          p4.setRequired(false);
          p4.setDefaultValue("false");
          p4.setModel(investCarbon);
          params.add(p4);

          investCarbon.setParameters(params);
          models.save(investCarbon);
      }
    };
  }
}
