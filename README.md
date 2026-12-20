# Mini Ride-Share Platform (Spring Boot + Kafka + K8s)

*This doc will be updated as I progress through implementation.*

*I'm going for an MVP implementation first, and then pivot to optimizing and refactoring. Initial focus is on getting my local infra setup (Helm/k8s/Github Actions) and barebone decoupled microservices and inter-service communication. Once that is done, I will move to resilience, fault tolerance and optimization aspects.*

## Project Summary

This project is a small ride-share style app I'm building to practice and demo that I can take something from idea to production-ish setup.

It covers the full flow: 

- writing backend services in Java/Spring Boot, 
- wiring async events with Kafka, 
- storing core data in Postgres with PostGIS,
- write a location matching algorithm
- using Redis for live driver locations that expire,
- keeping payments as JSON documents in MongoDB, and
- Finish with some Go components

Then I deploy everything on **Kubernetes** and manage releases the **GitOps** way with ArgoCD on a **Bare-Metal cluster**. Also, I will be adding **Terraform** for provisioning clusters in *GCP* and *AWS* to deploy this app. 

Hardware - R720 PowerEdge Server x 4 (From my **Homelab**)

The goal isn’t to build a full Uber clone - it’s to show practical engineering skills across:

- service design and API development
- event-driven architecture
- caching + database usage
- containerization and K8s deployment
- CI/CD + GitOps workflows
- basic scaling patterns (replicas, Kafka partitions, stateless services)

You can think of it as a “real-world-ish” demo project that proves I can design, code, ship, and scale a distributed system with a modern stack.

---
## Diagrams & Screenshots

![Architecture diagram](docs/images/arch-diagram.svg)

## Argo CD
![ArgoCD](docs/images/argo-cd.png)

## Github Actions
![Github Actions](docs/images/github-actions-build.png)

## Admin Dashboard
![Admin Dashboard](docs/images/admin-dashboard.png)

---

## Technical Details

*TODO: Update README as I progress through implementation*

### App will (probably) contain

- auth-gateway-service
- rider-service
- driver-service
- dispatch-engine
- location-tracker
- admin-service
- payment-service
- charging-service
- fake-gateway (Go)
- common-dto

### K8s related setup

- Enabled metallb for provisioning LBs
- Enabled microk8s dashboard
- Installed argocd
- brought in remote config from cluster host into laptop
- patched svc for k8s and argocd dashboards
  > kubectl patch svc kubernetes-dashboard-kong-proxy -n kubernetes-dashboard -p '{"spec": {"type": "LoadBalancer"}}'
  >
  > kubectl patch svc argocd-server -n kubernetes-dashboard -p '{"spec": {"type": "LoadBalancer"}}'


Things to automate
- Configure postgres password, jwt secret, dockerhub as secrets outside of git
- Creating ingress-controller(nginx) & Patch it to type LB
 > kubectl apply -f https://raw.githubusercontent.com/kubernetes/ingress-nginx/controller-v1.10.1/deploy/static/provider/baremetal/deploy.yaml
 >
 > kubectl patch svc ingress-nginx-controller -n ingress-nginx -p '{"spec": {"type": "LoadBalancer"}}'

## Admin dashboard and simulation

Create an admin account once (needs `kubectl` access, as the public API cannot create admins):

> python3 simulation/create_admin.py \<username>

Open `http://<ingress-ip>/admin` and sign in to see drivers, riders, live activity, and ride requests with their fare and payment status. Then start some traffic in two terminals, and stop either one with Ctrl-C:

> python3 simulation/drivers.py --count 5
>
> python3 simulation/riders.py --count 3

## Payments

When a ride finishes, payment-service works out the fare, saves it in MongoDB as `PENDING` and publishes `payment-pending.v1`. charging-service then charges it at the fake gateway, and the payment becomes `PAID` or `FAILED`. No real money is involved.

The gateway fails on purpose at rates set in `deployment/helm-charts/fake-gateway/values.yaml`: it declines charges, returns errors, and charges without replying. Charging-service always repeats a charge with the same idempotency key, the `paymentId`, so a rider is never charged twice. A payment only becomes `FAILED` when the gateway says so; without a clear answer it stays `PENDING` and is tried again.

| Setting | Default |
|---|---|
| `flatFare` | 3.00 |
| `ratePerKm` | 1.50 |
| `distanceFactor` (multiplies the straight-line distance) | 1.0 |
| `driverSharePercent` (of the fare before tax) | 75 |
| `taxes` (a list of `name` and `ratePercent`) | HST 13% |
| `currency` | CAD |

Change them under `payment` in `deployment/helm-charts/payment-service/values.yaml`. Riders can see their own payments at `GET /api/payment/{rideId}`, and admins can see all of them.

## Deploying a change

1. Push to `main` and run the *Build Microservices* action on `main` for the services that changed.
2. The action runs each service's tests while building its image. If they pass, it publishes the image with the commit SHA as its tag, then commits that tag to the service's Helm chart.
3. Press *Refresh* on the app in Argo CD, as its GitHub polling is turned off, and it rolls out the new tag. To roll back, revert the tag commit and refresh again.

## Documentation

- [Data flow](docs/data-flow.md): the services, their topics and their data
- [Changes in December 2026](docs/changes-2026-12.md): what changed and why

## Debugging

Notes on troubleshooting this setup: [Debugging](docs/Debugging.md).


## To Do

1. Move DTOs into a depedency model.
2. Move to a shared/overlayed Helm chart method since I have more services now.
3. Validating Admission Controllers
4. Create cursor skills for auto linting
5. Move Kafka to strimzi version.
6. Deploy an cache for images/dependencies etc.
7. Move the base images for deployment to minimal distroless images.
8. Add caching into Github actions for quicker build times.
9. Refactor to project level Helm chart from app level helm chart.
10. Tighten up CORS implementation.
11. Implement distributed locking for driver matching logic


Decisions :
1. Not using Spring security AuthenticationManagement for the MVP
2. Going with a shared secret on K8s for the jwt public key. Later move it into a JWKS endpoint on authservice and limit the public key to only one service. Need to think of trade offs there.
3. Not using an umbrella chart method and instead create a argo-cd app pointed at bitnami chart for Kafka. 
4. Not using a image cache like Nexus/Artifactory.
5. Not using Transactional Outbox Pattern till I finish the basics

