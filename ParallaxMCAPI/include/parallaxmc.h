#ifndef PARALLAXMC_H
#define PARALLAXMC_H

#include <stdbool.h>
#include <stdint.h>

#define PMC_API_VERSION 1

typedef struct PmcWorld PmcWorld;

typedef struct {
    double x, y, z;
    float qx, qy, qz, qw;
} PmcPose;

typedef struct {
    float lx, ly, lz;
    float ax, ay, az;
} PmcVelocity;

uint32_t pmc_api_version(void);
uint32_t pmc_body_count(const PmcWorld *world);
uint32_t pmc_body_ids(const PmcWorld *world, int32_t *out, uint32_t capacity);
bool pmc_body_pose(const PmcWorld *world, int32_t id, PmcPose *out);
bool pmc_body_velocity(const PmcWorld *world, int32_t id, PmcVelocity *out);
float pmc_body_mass(const PmcWorld *world, int32_t id);
bool pmc_body_apply_impulse(PmcWorld *world, int32_t id, float ix, float iy, float iz, double px, double py, double pz);
bool pmc_body_set_force(PmcWorld *world, int32_t id, float fx, float fy, float fz, float tx, float ty, float tz);
bool pmc_terrain_solid(const PmcWorld *world, double x, double y, double z);

#endif
