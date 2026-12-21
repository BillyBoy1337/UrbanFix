INSERT INTO charger(id, operator_id, name, address, zone, latitude, longitude, category, connector, power_kw, price_per_kwh, active)
VALUES
('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000021',
 'Praça da Devesa', 'Praça de Camões, Castelo Branco', 'Centro', 39.82301, -7.49143, 'EV_CHARGER', 'Type 2', 22, 0.30, true),
('20000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000021',
 'Praça da Devesa Express', 'Praça de Camões, Castelo Branco', 'Centro', 39.82308, -7.49152, 'EV_CHARGER', 'CCS Combo 2', 75, 0.41, true),
('20000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000021',
 'Jardim do Paço', 'Rua Bartolomeu da Costa, Castelo Branco', 'Norte', 39.82922, -7.49165, 'EV_CHARGER', 'Type 2', 22, 0.33, true),
('20000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000021',
 'Escola Superior de Tecnologia', 'Avenida do Empresário, Castelo Branco', 'Sul', 39.81242, -7.50047, 'EV_CHARGER', 'CCS Combo 2', 50, 0.37, true),
('20000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000022',
 'Estação Ferroviária', 'Largo da Estação, Castelo Branco', 'Centro', 39.81581, -7.49505, 'EV_CHARGER', 'Type 2', 22, 0.31, true),
('20000000-0000-4000-8000-000000000006', '10000000-0000-4000-8000-000000000022',
 'Zona Industrial', 'Rua A, Zona Industrial, Castelo Branco', 'Sul', 39.80064, -7.49085, 'EV_CHARGER', 'CCS Combo 2', 150, 0.45, true)
ON CONFLICT (id) DO NOTHING;
